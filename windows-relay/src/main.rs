//! Low-profile Star Citizen 5.0 LIVE -> Android Phone Companion telemetry relay.
//! Uses CIG's official `sc-telemetry-client` crate (`sc-5.0.4`), Windows DPAPI secret storage,
//! safe `USER.cfg` passphrase auto-discovery, interactive `--configure` setup, and encrypted LAN `wss://` with QR pairing.

use std::io::{self, BufRead, IsTerminal, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::AtomicUsize;
use std::time::Duration;

use clap::Parser;
use qrcode::QrCode;
use qrcode::render::unicode;
use sc_telemetry_client::{ConnectionStatus, Passphrase, stream};
use serde::Serialize;
use tokio::sync::watch;
use tracing::{info, warn};

use sc_wear_relay::{
    config::{
        MAX_CLIENTS, MAX_COALESCE_MS, MIN_CLIENTS, MIN_COALESCE_MS, MIN_PORT, RelayConfig,
        StoredSecrets, data_dir, generate_pairing_token, load_or_create_config,
        load_or_create_secrets, save_config, save_secrets, validate_coalesce_ms,
        validate_max_clients, validate_port,
    },
    passphrase::auto_discover_passphrase,
    telemetry::{PlayerTelemetrySnapshot, SnapshotCoalescer, WireConnectionState},
    tls::{load_or_create_tls, rotate_tls},
    ws_server::{WsServerState, run_wss_server},
};

#[derive(Debug, Parser)]
#[command(
    name = "sc-wear-relay",
    version,
    about = "Unofficial low-profile Star Citizen 5.0 player telemetry relay for Android Phone Companion & Wear OS"
)]
struct Cli {
    /// Open the interactive configuration wizard (passphrase, port, coalesce interval, clients, game dir, token/cert rotation).
    #[arg(long)]
    configure: bool,

    /// Show current relay configuration and secret status (secrets and user paths redacted) and exit.
    #[arg(long)]
    status: bool,

    /// Prompt interactively via stdin to set/update the Star Citizen Game Telemetry Passphrase (saved with Windows DPAPI).
    #[arg(long)]
    set_passphrase: bool,

    /// Attempt to auto-discover `server.game.telemetry.passphrase` from Star Citizen's `USER.cfg` and save it via DPAPI.
    #[arg(long)]
    auto_discover: bool,

    /// Print the QR code and pairing summary for the Android Phone Companion App and exit.
    #[arg(long)]
    show_pairing: bool,

    /// Print raw pairing JSON (for pasting into the Android Phone Companion App) and exit.
    #[arg(long)]
    show_pairing_json: bool,

    /// Rotate the Android Phone Companion pairing token (requires re-pairing phone).
    #[arg(long)]
    rotate_token: bool,

    /// Rotate the self-signed LAN TLS certificate and DPAPI-protected private key (requires re-pairing phone).
    #[arg(long)]
    rotate_cert: bool,

    /// Update the LAN `wss://` listen port (1024-65535, saved to `config.toml`).
    #[arg(long)]
    port: Option<u16>,

    /// Update the snapshot coalescing interval in milliseconds (100-5000, saved to `config.toml`).
    #[arg(long)]
    coalesce_ms: Option<u64>,

    /// Update the maximum concurrent phone companion clients (1-8, saved to `config.toml`).
    #[arg(long)]
    max_clients: Option<usize>,

    /// Update a custom Star Citizen channel folder for `USER.cfg` discovery (e.g. `D:\StarCitizen\LIVE`).
    #[arg(long)]
    game_dir: Option<PathBuf>,

    /// Clear the saved custom Star Citizen channel folder from `config.toml`.
    #[arg(long)]
    clear_game_dir: bool,

    /// Reset `config.toml` back to default settings (preserves DPAPI secrets and TLS certificate).
    #[arg(long)]
    reset_config: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PairingPayload {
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
                .unwrap_or_else(|_| "sc_wear_relay=info".into()),
        )
        .init();

    let cli = Cli::parse();
    let dir = data_dir()?;
    let mut cfg = load_or_create_config(&dir)?;
    let mut secrets = load_or_create_secrets(&dir)?;
    let lan_ip = local_ip_address::local_ip().ok();

    let has_config_flag = cli.reset_config
        || cli.port.is_some()
        || cli.coalesce_ms.is_some()
        || cli.max_clients.is_some()
        || cli.game_dir.is_some()
        || cli.clear_game_dir
        || cli.rotate_token
        || cli.rotate_cert;
    let has_query_flag = cli.status || cli.show_pairing || cli.show_pairing_json;
    let has_any_action = cli.configure
        || cli.set_passphrase
        || cli.auto_discover
        || has_config_flag
        || has_query_flag;

    if cli.reset_config {
        cfg = RelayConfig::default();
        save_config(&dir, &cfg)?;
        info!("Reset config.toml to default settings (secrets and TLS certificate preserved)");
    }
    if let Some(port) = cli.port {
        cfg.listen_port = validate_port(port)?;
        save_config(&dir, &cfg)?;
        info!(port = cfg.listen_port, "Updated LAN listen port in config.toml");
    }
    if let Some(coalesce_ms) = cli.coalesce_ms {
        cfg.coalesce_ms = validate_coalesce_ms(coalesce_ms)?;
        save_config(&dir, &cfg)?;
        info!(
            coalesce_ms = cfg.coalesce_ms,
            "Updated snapshot coalesce interval in config.toml"
        );
    }
    if let Some(max_clients) = cli.max_clients {
        cfg.max_clients = validate_max_clients(max_clients)?;
        save_config(&dir, &cfg)?;
        info!(
            max_clients = cfg.max_clients,
            "Updated max concurrent phone clients in config.toml"
        );
    }
    if let Some(game_dir) = cli.game_dir {
        cfg.custom_game_dir = Some(game_dir);
        save_config(&dir, &cfg)?;
        info!("Updated custom Star Citizen directory in config.toml");
    }
    if cli.clear_game_dir {
        cfg.custom_game_dir = None;
        save_config(&dir, &cfg)?;
        info!("Cleared custom Star Citizen directory from config.toml");
    }
    if cli.rotate_token {
        secrets.pairing_token = generate_pairing_token();
        save_secrets(&dir, &secrets)?;
        info!("Rotated phone pairing token (saved via Windows DPAPI)");
    }

    let mut tls = if cli.rotate_cert {
        let rotated = rotate_tls(&dir, lan_ip)?;
        info!(
            cert_prefix = %short_fingerprint(&rotated.cert_sha256_hex),
            "Rotated LAN TLS certificate and DPAPI private key"
        );
        rotated
    } else {
        load_or_create_tls(&dir, lan_ip)?
    };

    if cli.set_passphrase {
        let entered = prompt_passphrase_stdin()?;
        validate_non_empty_passphrase(&entered)?;
        secrets.sc_passphrase = Some(entered);
        save_secrets(&dir, &secrets)?;
        info!("Saved Star Citizen Game Telemetry Passphrase (encrypted via Windows DPAPI)");
        if !cli.configure && !cli.show_pairing && !cli.show_pairing_json && !cli.status {
            return Ok(());
        }
    }

    if cli.configure {
        let should_start = run_configure_wizard(&dir, &mut cfg, &mut secrets, &mut tls, lan_ip)?;
        if !should_start {
            return Ok(());
        }
    } else if cli.auto_discover || (!has_query_flag && secrets.sc_passphrase.is_none()) {
        if let Some(found) = auto_discover_passphrase(cfg.custom_game_dir.as_deref()) {
            info!(
                channel = %found.source_channel,
                "Auto-discovered telemetry passphrase from USER.cfg"
            );
            secrets.sc_passphrase = Some(found.raw_value);
            save_secrets(&dir, &secrets)?;
        } else if cli.auto_discover {
            warn!(
                "No `server.game.telemetry.passphrase` found in standard Star Citizen USER.cfg locations. Run with `--configure` or `--set-passphrase`."
            );
            return Ok(());
        }
    }

    if cli.status {
        print_status(&dir, &cfg, &secrets, lan_ip, &tls.cert_sha256_hex);
        if !cli.show_pairing && !cli.show_pairing_json {
            return Ok(());
        }
    }

    if cli.show_pairing_json {
        let payload = build_pairing_payload(lan_ip, cfg.listen_port, &secrets.pairing_token, &tls.cert_sha256_hex);
        println!("{}", serde_json::to_string_pretty(&payload)?);
        return Ok(());
    }

    if cli.show_pairing {
        print_pairing_qr(lan_ip, cfg.listen_port, &secrets.pairing_token, &tls.cert_sha256_hex)?;
        return Ok(());
    }

    if !cli.configure && has_config_flag {
        return Ok(());
    }

    if !has_any_action && secrets.sc_passphrase.is_none() && io::stdin().is_terminal() {
        let answer = prompt_line(
            "No Star Citizen Game Telemetry Passphrase is configured yet. Open configuration wizard now? [Y/n]: ",
        )?;
        if answer.is_empty() || answer.eq_ignore_ascii_case("y") || answer.eq_ignore_ascii_case("yes") {
            let should_start = run_configure_wizard(&dir, &mut cfg, &mut secrets, &mut tls, lan_ip)?;
            if !should_start {
                return Ok(());
            }
        }
    }

    let parsed_passphrase = match secrets.sc_passphrase.as_deref() {
        Some(raw) => Passphrase::parse(raw).ok().flatten(),
        None => None,
    };

    if parsed_passphrase.is_none() {
        warn!("No Star Citizen Game Telemetry Passphrase configured yet.");
        warn!("Copy it from Star Citizen: Options -> Comms, FOIP, VR & Head Tracking -> Game Telemetry Passphrase");
        warn!("Then run: sc-wear-relay --configure (or sc-wear-relay --set-passphrase).");
    }

    print_pairing_qr(lan_ip, cfg.listen_port, &secrets.pairing_token, &tls.cert_sha256_hex)?;

    let (snapshot_tx, snapshot_rx) =
        watch::channel(PlayerTelemetrySnapshot::offline(WireConnectionState::Connecting));

    let ws_state = Arc::new(WsServerState {
        expected_token: secrets.pairing_token.clone(),
        max_clients: cfg.max_clients,
        active_clients: AtomicUsize::new(0),
        snapshot_rx,
    });

    let listen_addr = SocketAddr::new(IpAddr::V4(Ipv4Addr::UNSPECIFIED), cfg.listen_port);
    let ws_handle = tokio::spawn(run_wss_server(listen_addr, tls.acceptor, ws_state));

    let (senders, receivers) = stream::channels();
    let mut sc_task = Some(stream::spawn(
        stream::Dial {
            addr: cfg.sc_addr.clone(),
            passphrase: parsed_passphrase,
            after_rejection: false,
            fast_until: None,
        },
        senders,
    ));

    let mut coalescer = SnapshotCoalescer::new(Duration::from_millis(cfg.coalesce_ms));
    let mut poll = tokio::time::interval(Duration::from_millis(100));
    let mut unauth_aborted = false;

    info!(endpoint = %cfg.sc_addr, "Connecting to Star Citizen 5.0 LIVE local telemetry service");

    loop {
        tokio::select! {
            _ = tokio::signal::ctrl_c() => {
                info!("Shutting down sc-wear-relay");
                break;
            }
            _ = poll.tick() => {
                if unauth_aborted {
                    continue;
                }
                let status = receivers.status.borrow().clone();
                if matches!(status, ConnectionStatus::Unauthenticated) {
                    unauth_aborted = true;
                    warn!("Star Citizen rejected the passphrase (UNAUTHENTICATED). Stopping retries immediately — update via `sc-wear-relay --configure` or `--set-passphrase`.");
                    let _ = snapshot_tx.send(PlayerTelemetrySnapshot::offline(WireConnectionState::Unauthenticated));
                    if let Some(handle) = sc_task.take() {
                        handle.abort();
                    }
                    continue;
                }
                let frame = receivers.frames.borrow().clone();
                let contract = receivers.contract.borrow().clone();
                let contract_details = contract.current().and_then(|c| c.details.as_deref());
                if let Some(snapshot) = coalescer.build_and_decide(&status, frame.as_ref(), contract_details) {
                    let _ = snapshot_tx.send(snapshot);
                }
            }
        }
    }

    if let Some(handle) = sc_task.take() {
        handle.abort();
    }
    ws_handle.abort();
    Ok(())
}

fn run_configure_wizard(
    dir: &Path,
    cfg: &mut RelayConfig,
    secrets: &mut StoredSecrets,
    tls: &mut sc_wear_relay::tls::RelayTls,
    lan_ip: Option<IpAddr>,
) -> Result<bool, Box<dyn std::error::Error>> {
    loop {
        let host = lan_ip
            .map(|ip| ip.to_string())
            .unwrap_or_else(|| "127.0.0.1".to_owned());
        let passphrase_state = if secrets.sc_passphrase.is_some() {
            "configured (DPAPI)"
        } else {
            "not set"
        };
        let game_dir_display = cfg
            .custom_game_dir
            .as_deref()
            .map(redact_path)
            .unwrap_or_else(|| "(auto default RSI folders)".to_owned());

        println!("\n=== SuitLink Windows Relay Configuration ===");
        println!("Config dir:        {}", redact_path(dir));
        println!("LAN endpoint:      wss://{}:{}", host, cfg.listen_port);
        println!("SC endpoint:       {} (loopback only)", cfg.sc_addr);
        println!("TLS SHA-256:       {}...", short_fingerprint(&tls.cert_sha256_hex));
        println!("--------------------------------------------");
        println!("1) Auto-discover passphrase from USER.cfg  [current: {passphrase_state}]");
        println!("2) Enter/paste passphrase manually");
        println!("3) Clear saved passphrase");
        println!("4) Set LAN listen port                     [current: {}]", cfg.listen_port);
        println!("5) Set coalesce interval (ms)              [current: {} ms]", cfg.coalesce_ms);
        println!("6) Set max concurrent phone clients        [current: {}]", cfg.max_clients);
        println!("7) Set or clear custom game directory      [current: {game_dir_display}]");
        println!("8) Rotate phone pairing token              [requires re-pairing phone]");
        println!("9) Rotate LAN TLS certificate              [requires re-pairing phone]");
        println!("0) Save & start relay");
        println!("q) Save & exit");
        println!("============================================");

        let choice = prompt_line("Select an option: ")?;
        match choice.as_str() {
            "1" => match auto_discover_passphrase(cfg.custom_game_dir.as_deref()) {
                Some(found) => {
                    secrets.sc_passphrase = Some(found.raw_value);
                    save_secrets(dir, secrets)?;
                    println!(
                        "Auto-discovered passphrase from {} USER.cfg and saved via DPAPI.",
                        found.source_channel
                    );
                }
                None => {
                    println!(
                        "No `server.game.telemetry.passphrase` found in USER.cfg. Use option 2 to enter it manually or option 7 to set a custom folder."
                    );
                }
            },
            "2" => {
                let entered = prompt_passphrase_stdin()?;
                match validate_non_empty_passphrase(&entered) {
                    Ok(()) => {
                        secrets.sc_passphrase = Some(entered);
                        save_secrets(dir, secrets)?;
                        println!("Saved Game Telemetry Passphrase (encrypted via Windows DPAPI).");
                    }
                    Err(msg) => println!("Error: {msg}"),
                }
            }
            "3" => {
                secrets.sc_passphrase = None;
                save_secrets(dir, secrets)?;
                println!("Cleared saved Game Telemetry Passphrase.");
            }
            "4" => {
                let raw = prompt_line(&format!(
                    "LAN listen port ({MIN_PORT}-65535) [{}]: ",
                    cfg.listen_port
                ))?;
                if !raw.is_empty() {
                    match raw.parse::<u16>().map_err(|e| e.to_string()).and_then(validate_port) {
                        Ok(port) => {
                            cfg.listen_port = port;
                            save_config(dir, cfg)?;
                            println!("Saved LAN listen port: {port}");
                        }
                        Err(msg) => println!("Error: {msg}"),
                    }
                }
            }
            "5" => {
                let raw = prompt_line(&format!(
                    "Coalesce interval in ms ({MIN_COALESCE_MS}-{MAX_COALESCE_MS}) [{}]: ",
                    cfg.coalesce_ms
                ))?;
                if !raw.is_empty() {
                    match raw
                        .parse::<u64>()
                        .map_err(|e| e.to_string())
                        .and_then(validate_coalesce_ms)
                    {
                        Ok(ms) => {
                            cfg.coalesce_ms = ms;
                            save_config(dir, cfg)?;
                            println!("Saved coalesce interval: {ms} ms");
                        }
                        Err(msg) => println!("Error: {msg}"),
                    }
                }
            }
            "6" => {
                let raw = prompt_line(&format!(
                    "Max concurrent phone clients ({MIN_CLIENTS}-{MAX_CLIENTS}) [{}]: ",
                    cfg.max_clients
                ))?;
                if !raw.is_empty() {
                    match raw
                        .parse::<usize>()
                        .map_err(|e| e.to_string())
                        .and_then(validate_max_clients)
                    {
                        Ok(count) => {
                            cfg.max_clients = count;
                            save_config(dir, cfg)?;
                            println!("Saved max concurrent clients: {count}");
                        }
                        Err(msg) => println!("Error: {msg}"),
                    }
                }
            }
            "7" => {
                let raw = prompt_line(
                    "Custom Star Citizen channel folder (or 'clear' to reset to defaults): ",
                )?;
                if raw.eq_ignore_ascii_case("clear") {
                    cfg.custom_game_dir = None;
                    save_config(dir, cfg)?;
                    println!("Cleared custom game directory.");
                } else if !raw.is_empty() {
                    cfg.custom_game_dir = Some(PathBuf::from(raw));
                    save_config(dir, cfg)?;
                    println!("Saved custom game directory.");
                }
            }
            "8" => {
                secrets.pairing_token = generate_pairing_token();
                save_secrets(dir, secrets)?;
                println!("Rotated phone pairing token (saved via Windows DPAPI). Re-pair your phone.");
            }
            "9" => {
                *tls = rotate_tls(dir, lan_ip)?;
                println!(
                    "Rotated LAN TLS certificate (new SHA-256 prefix: {}...). Re-pair your phone.",
                    short_fingerprint(&tls.cert_sha256_hex)
                );
            }
            "0" => {
                save_config(dir, cfg)?;
                save_secrets(dir, secrets)?;
                println!("Configuration saved. Starting relay...");
                return Ok(true);
            }
            "q" | "Q" => {
                save_config(dir, cfg)?;
                save_secrets(dir, secrets)?;
                println!("Configuration saved.");
                return Ok(false);
            }
            _ => println!("Invalid selection. Choose 0-9 or q."),
        }
    }
}

fn print_status(
    dir: &Path,
    cfg: &RelayConfig,
    secrets: &StoredSecrets,
    lan_ip: Option<IpAddr>,
    cert_sha256: &str,
) {
    let host = lan_ip
        .map(|ip| ip.to_string())
        .unwrap_or_else(|| "127.0.0.1".to_owned());
    println!("SuitLink Windows Relay Status");
    println!("  Data directory:    {}", redact_path(dir));
    println!("  SC endpoint:       {} (loopback only)", cfg.sc_addr);
    println!("  LAN endpoint:      wss://{}:{}", host, cfg.listen_port);
    println!("  Coalesce interval: {} ms", cfg.coalesce_ms);
    println!("  Max clients:       {}", cfg.max_clients);
    println!(
        "  Custom game dir:   {}",
        cfg.custom_game_dir
            .as_deref()
            .map(redact_path)
            .unwrap_or_else(|| "(auto default RSI folders)".to_owned())
    );
    println!(
        "  Passphrase:        {}",
        if secrets.sc_passphrase.is_some() {
            "configured (DPAPI, [REDACTED])"
        } else {
            "not set"
        }
    );
    println!("  Pairing token:     configured (DPAPI, [REDACTED])");
    println!("  Cert SHA-256:      {}...", short_fingerprint(cert_sha256));
}

fn validate_non_empty_passphrase(entered: &str) -> Result<(), String> {
    if entered.trim().is_empty() {
        return Err("Passphrase cannot be empty.".to_owned());
    }
    match Passphrase::parse(entered) {
        Ok(Some(_)) => Ok(()),
        Ok(None) => Err("Passphrase cannot be empty.".to_owned()),
        Err(e) => Err(format!("Invalid passphrase: {e}")),
    }
}

fn prompt_line(prompt: &str) -> io::Result<String> {
    print!("{prompt}");
    io::stdout().flush()?;
    let mut line = String::new();
    io::stdin().lock().read_line(&mut line)?;
    Ok(line.trim().to_owned())
}

fn prompt_passphrase_stdin() -> io::Result<String> {
    prompt_line("Paste Star Citizen Game Telemetry Passphrase and press Enter: ")
}

fn short_fingerprint(hex: &str) -> &str {
    &hex[..16.min(hex.len())]
}

fn redact_path(path: &Path) -> String {
    let raw = path.display().to_string();
    if let Some(profile) = std::env::var_os("USERPROFILE").and_then(|v| v.into_string().ok()) {
        if !profile.is_empty() && raw.to_ascii_lowercase().starts_with(&profile.to_ascii_lowercase()) {
            return format!("<USERPROFILE>{}", &raw[profile.len()..]);
        }
    }
    raw
}

fn build_pairing_payload(
    lan_ip: Option<IpAddr>,
    port: u16,
    token: &str,
    cert_sha256: &str,
) -> PairingPayload {
    let host = lan_ip
        .map(|ip| ip.to_string())
        .unwrap_or_else(|| "127.0.0.1".to_owned());
    PairingPayload {
        host,
        port,
        token: token.to_owned(),
        cert_sha256: cert_sha256.to_owned(),
    }
}

fn print_pairing_qr(
    lan_ip: Option<IpAddr>,
    port: u16,
    token: &str,
    cert_sha256: &str,
) -> Result<(), Box<dyn std::error::Error>> {
    let payload = build_pairing_payload(lan_ip, port, token, cert_sha256);
    let json = serde_json::to_string(&payload)?;
    let code = QrCode::new(json.as_bytes())?;
    let rendered = code
        .render::<unicode::Dense1x2>()
        .dark_color(unicode::Dense1x2::Light)
        .light_color(unicode::Dense1x2::Dark)
        .build();

    println!("\n=== Scan in Android Phone Companion App ===");
    println!("{rendered}");
    println!("Host: {}:{}", payload.host, payload.port);
    println!("Cert SHA-256: {}...", short_fingerprint(cert_sha256));
    println!("Use `--show-pairing-json` to copy the raw pairing payload.");
    println!("===========================================\n");
    Ok(())
}
