//! Dev-only QA harness powered by CIG's official `sc-telemetry-mock` crate (`sc-5.0.4`).
//! Never included in release `sc-wear-relay.exe`.
//!
//! Runs CIG's official mock gRPC server on a loopback port, connects our real
//! `sc-telemetry-client` + `SnapshotCoalescer` + encrypted LAN `wss://` server (for Phone_API36
//! via `10.0.2.2:8443`), and broadcasts coalesced snapshots to `emulator-5554` (`WearOS7_Round`)
//! via the debug-build-only `DebugTelemetryReceiver`.

use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::process::Command;
use std::sync::Arc;
use std::sync::atomic::AtomicUsize;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use sc_telemetry_client::{Passphrase, stream};
use sc_telemetry_mock::{AfterFrames, MockServer};
use sc_telemetry_proto::v1::{
    ActorContract, ActorEnvironment, ActorFrame, ActorLocation, ActorLocomotionState, ActorState,
    ActorVitals, ContractDetails, ContractObjective, FrameHeader, GameFrame, GameState, Gauge,
    LocationName, TelemetryStreamResponse,
};
use sc_wear_relay::{
    config::{data_dir, load_or_create_config, load_or_create_secrets},
    telemetry::{PlayerTelemetrySnapshot, SnapshotCoalescer, WireConnectionState},
    tls::load_or_create_tls,
    ws_server::{WsServerState, run_wss_server},
};
use serde::Serialize;
use tokio::sync::watch;
use tracing::info;

const TEST_PASSPHRASE: &str = "cig-local-test-passphrase";
const ADB_PATH: &str = r"C:\Users\Frazer\AppData\Local\Android\Sdk\platform-tools\adb.exe";
const WEAR_SERIAL: &str = "emulator-5554";
const WEAR_RECEIVER: &str =
    "com.unofficial.mobiglas.placeholder/com.unofficial.mobiglas.wear.debug.DebugTelemetryReceiver";

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct EmulatorPairingPayload {
    host: String,
    port: u16,
    token: String,
    cert_sha256: String,
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "info".into()),
        )
        .init();

    let dir = data_dir()?;
    let cfg = load_or_create_config(&dir)?;
    let secrets = load_or_create_secrets(&dir)?;
    let tls = load_or_create_tls(&dir, None)?;

    let pairing = EmulatorPairingPayload {
        host: "10.0.2.2".to_owned(),
        port: cfg.listen_port,
        token: secrets.pairing_token.clone(),
        cert_sha256: tls.cert_sha256_hex.clone(),
    };
    let pairing_json = serde_json::to_string(&pairing)?;
    println!("PAIRING_JSON={pairing_json}");

    let (snapshot_tx, snapshot_rx) =
        watch::channel(PlayerTelemetrySnapshot::offline(WireConnectionState::Connecting));

    let ws_state = Arc::new(WsServerState {
        expected_token: secrets.pairing_token.clone(),
        max_clients: 4,
        active_clients: AtomicUsize::new(0),
        snapshot_rx,
    });
    let listen_addr = SocketAddr::new(IpAddr::V4(Ipv4Addr::UNSPECIFIED), cfg.listen_port);
    let ws_handle = tokio::spawn(run_wss_server(listen_addr, tls.acceptor, ws_state));

    let mut cycle = 0u64;
    let mut coalescer = SnapshotCoalescer::new(Duration::from_millis(800));

    loop {
        cycle += 1;
        let frames = build_scenario_frames(cycle * 100);
        let mock = MockServer::builder()
            .frames(frames)
            .interval(Duration::from_millis(1200))
            .passphrase(TEST_PASSPHRASE)
            .after_frames(AfterFrames::EndStream)
            .start()
            .await;

        info!(
            cycle,
            mock_addr = %mock.addr(),
            "CIG sc-telemetry-mock cycle started (Area18 -> Pyro Bloom EVA -> Critical Recovery)"
        );

        let (senders, receivers) = stream::channels();
        let sc_task = stream::spawn(
            stream::Dial {
                addr: mock.addr().to_string(),
                passphrase: Passphrase::parse(TEST_PASSPHRASE)?,
                after_rejection: false,
                fast_until: None,
            },
            senders,
        );

        let mut poll = tokio::time::interval(Duration::from_millis(400));
        let mut last_seq = 0u64;
        let cycle_deadline = tokio::time::Instant::now() + Duration::from_secs(34);

        while tokio::time::Instant::now() < cycle_deadline {
            poll.tick().await;
            let status = receivers.status.borrow().clone();
            let frame = receivers.frames.borrow().clone();
            let contract = receivers.contract.borrow().clone();
            let contract_details = contract.current().and_then(|c| c.details.as_deref());

            if let Some(snapshot) =
                coalescer.build_and_decide(&status, frame.as_ref(), contract_details)
            {
                if snapshot.sequence != last_seq && snapshot.sequence > 0 {
                    last_seq = snapshot.sequence;
                    info!(
                        seq = snapshot.sequence,
                        loc = ?snapshot.location_local,
                        hp = ?snapshot.health_pct,
                        o2 = ?snapshot.blood_oxygen_pct,
                        atmo = ?snapshot.breathable_atmosphere,
                        rad = ?snapshot.ambient_radiation_rate,
                        "Emitting CIG mock snapshot"
                    );
                    let json = serde_json::to_string(&snapshot)?;
                    inject_into_watch_emulator(&json);
                }
                let _ = snapshot_tx.send(snapshot);
            }
        }

        sc_task.abort();
        mock.shutdown().await;
        if tokio::signal::ctrl_c().now_or_never().is_some() {
            break;
        }
    }

    ws_handle.abort();
    Ok(())
}

trait NowOrNever {
    fn now_or_never(&mut self) -> Option<()>;
}

impl<F: std::future::Future> NowOrNever for F {
    fn now_or_never(&mut self) -> Option<()> {
        None
    }
}

fn inject_into_watch_emulator(json: &str) {
    let b64 = encode_base64(json.as_bytes());
    let _ = Command::new(ADB_PATH)
        .args([
            "-s",
            WEAR_SERIAL,
            "shell",
            "am",
            "broadcast",
            "-a",
            "com.unofficial.mobiglas.DEBUG_INJECT_SNAPSHOT",
            "-n",
            WEAR_RECEIVER,
            "--es",
            "payload_b64",
            &b64,
        ])
        .output();
}

fn build_scenario_frames(base_seq: u64) -> Vec<TelemetryStreamResponse> {
    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_millis() as i64);

    let mut frames = Vec::new();
    let mut seq = base_seq;

    // Scenario 1 (8 frames): Area18 Station — Healthy / Safe
    for i in 0..8 {
        seq += 1;
        frames.push(make_frame(
            seq,
            now_ms + (seq as i64 * 1000),
            97.0,
            1.00,
            88.0,
            78.0,
            36.6,
            62.0 + (i % 3) as f32,
            1.00,
            1.00,
            0,
            20.0,
            0.00,
            true,
            ActorLocomotionState::OnFoot,
            820_817,
            0,
            "Stanton",
            "Area18",
            Some("ArcCorp"),
            true,
            1,
            if i == 0 {
                Some(ContractDetails {
                    contract_id: "cargo_priority_01".to_owned(),
                    title: "Priority Cargo".to_owned(),
                    giver_name: "Covalex Shipping".to_owned(),
                    current_objective: Some(ContractObjective {
                        text: "Deliver 2/4 boxes to Baijini Point".to_owned(),
                    }),
                    objectives_completed: 1,
                    objectives_total: 2,
                    ends_at_unix_ms: Some(now_ms + 3_600_000),
                })
            } else {
                None
            },
        ));
    }

    // Scenario 2 (8 frames): Pyro Bloom — EVA / Hazard Atmosphere / Radiation / CS 2
    for i in 0..8 {
        seq += 1;
        frames.push(make_frame(
            seq,
            now_ms + (seq as i64 * 1000),
            68.0 - (i as f32 * 2.0),
            0.82 - (i as f32 * 0.01),
            61.0,
            44.0,
            37.9,
            114.0 + (i % 4) as f32,
            0.34,
            0.014,
            1,
            46.5,
            0.85,
            false,
            ActorLocomotionState::Eva,
            820_817,
            2,
            "Pyro",
            "Bloom",
            None,
            false,
            2,
            if i == 0 {
                Some(ContractDetails {
                    contract_id: "bounty_pyro_02".to_owned(),
                    title: "Bounty Assessment".to_owned(),
                    giver_name: "Headhunters".to_owned(),
                    current_objective: Some(ContractObjective {
                        text: "Neutralize hostile outpost leader".to_owned(),
                    }),
                    objectives_completed: 2,
                    objectives_total: 3,
                    ends_at_unix_ms: Some(now_ms + 1_800_000),
                })
            } else {
                None
            },
        ));
    }

    // Scenario 3 (8 frames): Critical Health & Recovery
    let recovery = [
        (22.0, 0.64, 136.0, 1.65, false),
        (24.0, 0.68, 132.0, 1.40, false),
        (45.0, 0.78, 118.0, 0.85, false),
        (66.0, 0.86, 102.0, 0.35, true),
        (82.0, 0.94, 88.0, 0.10, true),
        (91.0, 0.97, 78.0, 0.05, true),
        (95.0, 0.99, 72.0, 0.00, true),
        (97.0, 1.00, 64.0, 0.00, true),
    ];
    for (idx, (hp, o2, hr, rad, breathable)) in recovery.into_iter().enumerate() {
        let i = idx;
        seq += 1;
        frames.push(make_frame(
            seq,
            now_ms + (seq as i64 * 1000),
            hp,
            o2,
            72.0,
            60.0,
            36.8,
            hr,
            1.00,
            1.00,
            if hp < 50.0 { 2 } else { 0 },
            22.0,
            rad,
            breathable,
            ActorLocomotionState::OnFoot,
            820_817,
            0,
            "Stanton",
            "Baijini Point",
            Some("ArcCorp"),
            true,
            3,
            if i == 0 {
                Some(ContractDetails {
                    contract_id: "med_recovery_03".to_owned(),
                    title: "Medical Transport".to_owned(),
                    giver_name: "ArcCorp Med".to_owned(),
                    current_objective: Some(ContractObjective {
                        text: "Stabilize vitals at Baijini Clinic".to_owned(),
                    }),
                    objectives_completed: 1,
                    objectives_total: 1,
                    ends_at_unix_ms: Some(now_ms + 900_000),
                })
            } else {
                None
            },
        ));
    }

    frames
}

#[allow(clippy::too_many_arguments)]
fn make_frame(
    sequence: u64,
    game_time_unix_ms: i64,
    health: f32,
    oxygen_ratio: f32,
    hunger: f32,
    thirst: f32,
    body_temp_c: f32,
    heart_rate: f32,
    gravity_g: f32,
    pressure_atm: f32,
    intoxication_level: i32,
    external_temp_c: f32,
    ambient_radiation_rate: f32,
    breathable_atmosphere: bool,
    locomotion: ActorLocomotionState,
    uec_balance: i64,
    crime_stat: u32,
    system_name: &str,
    local_name: &str,
    jurisdiction: Option<&str>,
    armistice_zone: bool,
    contract_revision: u32,
    contract_details: Option<ContractDetails>,
) -> TelemetryStreamResponse {
    TelemetryStreamResponse {
        header: Some(FrameHeader {
            sequence,
            game_time_unix_ms,
        }),
        game: Some(GameFrame {
            state: GameState::InGame as i32,
            menu_open: false,
            game_mode: "SC_Default".to_owned(),
            debug: None,
        }),
        actor: Some(ActorFrame {
            vitals: Some(ActorVitals {
                health: Some(Gauge {
                    current: health,
                    max: 100.0,
                }),
                oxygen: Some(Gauge {
                    current: oxygen_ratio,
                    max: 1.0,
                }),
                hunger: Some(Gauge {
                    current: hunger,
                    max: 100.0,
                }),
                thirst: Some(Gauge {
                    current: thirst,
                    max: 100.0,
                }),
                body_temperature: Some(Gauge {
                    current: body_temp_c,
                    max: 42.0,
                }),
                heart_rate,
                gravity: gravity_g,
                pressure: pressure_atm,
                intoxication_level,
            }),
            environment: Some(ActorEnvironment {
                external_temperature: external_temp_c,
                ambient_radiation_rate,
                breathable_atmosphere,
            }),
            state: Some(ActorState {
                locomotion: locomotion as i32,
                crew_role: 0,
                seat_name: String::new(),
                uec_balance,
                operator_mode: None,
                location: Some(ActorLocation {
                    hierarchy: vec![
                        LocationName {
                            id: system_name.to_lowercase(),
                            display_name: system_name.to_owned(),
                        },
                        LocationName {
                            id: local_name.to_lowercase().replace(' ', "_"),
                            display_name: local_name.to_owned(),
                        },
                    ],
                    jurisdiction: jurisdiction.map(|j| LocationName {
                        id: j.to_lowercase(),
                        display_name: j.to_owned(),
                    }),
                    armistice_zone,
                }),
                tracked_contract: Some(ActorContract {
                    revision: contract_revision,
                    details: contract_details,
                }),
                crime_stat,
                player_name: "TestPilot".to_owned(),
            }),
        }),
        ..TelemetryStreamResponse::default()
    }
}

fn encode_base64(input: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity((input.len() + 2) / 3 * 4);
    for chunk in input.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = if chunk.len() > 1 { chunk[1] as u32 } else { 0 };
        let b2 = if chunk.len() > 2 { chunk[2] as u32 } else { 0 };
        let triple = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[((triple >> 18) & 0x3F) as usize] as char);
        out.push(TABLE[((triple >> 12) & 0x3F) as usize] as char);
        if chunk.len() > 1 {
            out.push(TABLE[((triple >> 6) & 0x3F) as usize] as char);
        } else {
            out.push('=');
        }
        if chunk.len() > 2 {
            out.push(TABLE[(triple & 0x3F) as usize] as char);
        } else {
            out.push('=');
        }
    }
    out
}
