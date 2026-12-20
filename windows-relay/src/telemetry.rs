//! Player-only telemetry mapping and quantized coalescer (20 Hz -> <= 2 Hz)
//! translating CIG `sc-telemetry-client` / `sc-telemetry-proto` frames into
//! compact JSON snapshots matching `android/shared-protocol`.

use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use sc_telemetry_client::ConnectionStatus;
use sc_telemetry_proto::v1::{
    ActorCrewRole, ActorLocomotionState, ActorOperatorMode, ContractDetails, GameState,
    Gauge, TelemetryStreamResponse, game_event::GameEventType,
};
use serde::Serialize;

const ATM_TO_HPA: f32 = 1013.25;
pub const MAX_WIRE_BYTES: usize = 65_536;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum WireConnectionState {
    Disconnected,
    Connecting,
    Unauthenticated,
    StandbyFrontEnd,
    StandbyLoading,
    Active,
    Incapacitated,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum WireLocomotion {
    Unknown,
    OnFoot,
    Eva,
    Seated,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum WireIntoxication {
    Sober,
    Mild,
    Intoxicated,
    Overdosed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum WireLifeEvent {
    None,
    Spawn,
    Downed,
    Dead,
    Respawn,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TrackedContractWire {
    pub title: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub giver_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub objective_text: Option<String>,
    pub objectives_completed: u32,
    pub objectives_total: u32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ends_at_unix_ms: Option<i64>,
}

/// Strictly player-side telemetry snapshot (matches `android/shared-protocol` camelCase JSON).
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerTelemetrySnapshot {
    pub schema_version: u32,
    pub sequence: u64,
    pub updated_at_unix_ms: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub game_time_unix_ms: Option<i64>,
    pub connection_state: WireConnectionState,
    pub menu_open: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub game_mode: Option<String>,

    #[serde(skip_serializing_if = "Option::is_none")]
    pub health_pct: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub blood_oxygen_pct: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub hunger_pct: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub thirst_pct: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub body_temp_c: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub heart_rate_bpm: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub gravity_g: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pressure_hpa: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub intoxication_level: Option<WireIntoxication>,

    #[serde(skip_serializing_if = "Option::is_none")]
    pub external_temp_c: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ambient_radiation_rate: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub breathable_atmosphere: Option<bool>,

    pub locomotion: WireLocomotion,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub crew_role: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub seat_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub operator_mode: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub uec_balance: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub crime_stat: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub location_system: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub location_local: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub jurisdiction: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub armistice_zone: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tracked_contract: Option<TrackedContractWire>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub player_name: Option<String>,

    pub life_event: WireLifeEvent,
    pub life_event_sequence: u64,
}

impl PlayerTelemetrySnapshot {
    pub fn offline(state: WireConnectionState) -> Self {
        Self {
            schema_version: 1,
            sequence: 0,
            updated_at_unix_ms: now_unix_ms(),
            game_time_unix_ms: None,
            connection_state: state,
            menu_open: false,
            game_mode: None,
            health_pct: None,
            blood_oxygen_pct: None,
            hunger_pct: None,
            thirst_pct: None,
            body_temp_c: None,
            heart_rate_bpm: None,
            gravity_g: None,
            pressure_hpa: None,
            intoxication_level: None,
            external_temp_c: None,
            ambient_radiation_rate: None,
            breathable_atmosphere: None,
            locomotion: WireLocomotion::Unknown,
            crew_role: None,
            seat_name: None,
            operator_mode: None,
            uec_balance: None,
            crime_stat: None,
            location_system: None,
            location_local: None,
            jurisdiction: None,
            armistice_zone: None,
            tracked_contract: None,
            player_name: None,
            life_event: WireLifeEvent::None,
            life_event_sequence: 0,
        }
    }
}

pub struct SnapshotCoalescer {
    min_interval: Duration,
    last_emit: Option<Instant>,
    last_snapshot: Option<PlayerTelemetrySnapshot>,
    incapacitated: bool,
    last_life_event: WireLifeEvent,
    life_event_seq: u64,
}

impl SnapshotCoalescer {
    pub fn new(min_interval: Duration) -> Self {
        Self {
            min_interval,
            last_emit: None,
            last_snapshot: None,
            incapacitated: false,
            last_life_event: WireLifeEvent::None,
            life_event_seq: 0,
        }
    }

    pub fn build_and_decide(
        &mut self,
        status: &ConnectionStatus,
        frame: Option<&TelemetryStreamResponse>,
        cached_contract: Option<&ContractDetails>,
    ) -> Option<PlayerTelemetrySnapshot> {
        let next = self.map_snapshot(status, frame, cached_contract);
        let critical = self.is_critical_transition(&next);
        let interval_elapsed = self
            .last_emit
            .map_or(true, |t| t.elapsed() >= self.min_interval);
        let changed = self
            .last_snapshot
            .as_ref()
            .map_or(true, |prev| !materially_equal(prev, &next));

        if critical || (changed && interval_elapsed) {
            self.last_emit = Some(Instant::now());
            self.last_snapshot = Some(next.clone());
            Some(next)
        } else {
            None
        }
    }

    fn map_snapshot(
        &mut self,
        status: &ConnectionStatus,
        frame: Option<&TelemetryStreamResponse>,
        cached_contract: Option<&ContractDetails>,
    ) -> PlayerTelemetrySnapshot {
        match status {
            ConnectionStatus::Disconnected { .. } => {
                self.incapacitated = false;
                return PlayerTelemetrySnapshot::offline(WireConnectionState::Disconnected);
            }
            ConnectionStatus::Connecting => {
                return PlayerTelemetrySnapshot::offline(WireConnectionState::Connecting);
            }
            ConnectionStatus::Unauthenticated => {
                self.incapacitated = false;
                return PlayerTelemetrySnapshot::offline(WireConnectionState::Unauthenticated);
            }
            ConnectionStatus::Connected | ConnectionStatus::Stale => {}
        }

        let Some(frame) = frame else {
            return PlayerTelemetrySnapshot::offline(WireConnectionState::Connecting);
        };

        // Process discrete player lifecycle events (ignoring seat/vehicle noise)
        if let Some(events_frame) = frame.events.as_ref() {
            for ev in &events_frame.events {
                match GameEventType::try_from(ev.r#type).ok() {
                    Some(GameEventType::ActorDowned) => {
                        self.incapacitated = true;
                        self.last_life_event = WireLifeEvent::Downed;
                        self.life_event_seq += 1;
                    }
                    Some(GameEventType::ActorDead) => {
                        self.incapacitated = true;
                        self.last_life_event = WireLifeEvent::Dead;
                        self.life_event_seq += 1;
                    }
                    Some(GameEventType::ActorRespawn) => {
                        self.incapacitated = false;
                        self.last_life_event = WireLifeEvent::Respawn;
                        self.life_event_seq += 1;
                    }
                    Some(GameEventType::ActorSpawn) => {
                        self.incapacitated = false;
                        self.last_life_event = WireLifeEvent::Spawn;
                        self.life_event_seq += 1;
                    }
                    _ => {}
                }
            }
        }

        let game = frame.game.as_ref();
        let game_state = game
            .and_then(|g| GameState::try_from(g.state).ok())
            .unwrap_or(GameState::Unspecified);

        let connection_state = match game_state {
            GameState::FrontEnd => {
                self.incapacitated = false;
                WireConnectionState::StandbyFrontEnd
            }
            GameState::Loading => WireConnectionState::StandbyLoading,
            GameState::InGame => {
                if self.incapacitated {
                    WireConnectionState::Incapacitated
                } else {
                    WireConnectionState::Active
                }
            }
            GameState::Unspecified => WireConnectionState::StandbyFrontEnd,
        };

        let mut snap = PlayerTelemetrySnapshot::offline(connection_state);
        if let Some(header) = frame.header.as_ref() {
            snap.sequence = header.sequence;
            snap.game_time_unix_ms = Some(header.game_time_unix_ms);
        }
        if let Some(g) = game {
            snap.menu_open = g.menu_open;
            if !g.game_mode.is_empty() {
                snap.game_mode = Some(g.game_mode.clone());
            }
        }
        snap.life_event = self.last_life_event;
        snap.life_event_sequence = self.life_event_seq;

        let Some(actor) = frame.actor.as_ref() else {
            return snap;
        };

        if let Some(vitals) = actor.vitals.as_ref() {
            snap.health_pct = vitals.health.as_ref().and_then(gauge_pct_quantized);
            snap.blood_oxygen_pct = vitals.oxygen.as_ref().and_then(oxygen_pct_quantized);
            snap.hunger_pct = vitals.hunger.as_ref().and_then(gauge_pct_quantized);
            snap.thirst_pct = vitals.thirst.as_ref().and_then(gauge_pct_quantized);
            snap.body_temp_c = vitals
                .body_temperature
                .as_ref()
                .map(|g| round_step(g.current, 0.5));
            snap.heart_rate_bpm = Some(vitals.heart_rate.round() as i32);
            snap.gravity_g = Some(round_step(vitals.gravity, 0.05));
            snap.pressure_hpa = Some((vitals.pressure * ATM_TO_HPA).round() as i32);
            snap.intoxication_level = Some(match vitals.intoxication_level {
                0 => WireIntoxication::Sober,
                1 => WireIntoxication::Mild,
                2 => WireIntoxication::Intoxicated,
                _ => WireIntoxication::Overdosed,
            });
        }

        if let Some(env) = actor.environment.as_ref() {
            snap.external_temp_c = Some(round_step(env.external_temperature, 0.5));
            snap.ambient_radiation_rate = Some(round_step(env.ambient_radiation_rate, 0.05));
            snap.breathable_atmosphere = Some(env.breathable_atmosphere);
        }

        if let Some(state) = actor.state.as_ref() {
            snap.locomotion = match ActorLocomotionState::try_from(state.locomotion).ok() {
                Some(ActorLocomotionState::OnFoot) => WireLocomotion::OnFoot,
                Some(ActorLocomotionState::Eva) => WireLocomotion::Eva,
                Some(ActorLocomotionState::Seated) => WireLocomotion::Seated,
                _ => WireLocomotion::Unknown,
            };

            if snap.locomotion == WireLocomotion::Seated {
                snap.crew_role = match ActorCrewRole::try_from(state.crew_role).ok() {
                    Some(ActorCrewRole::Pilot) => Some("PILOT".to_owned()),
                    Some(ActorCrewRole::Gunner) => Some("GUNNER".to_owned()),
                    Some(ActorCrewRole::Crew) => Some("CREW".to_owned()),
                    _ => None,
                };
                if !state.seat_name.is_empty() {
                    snap.seat_name = Some(state.seat_name.clone());
                }
                snap.operator_mode = state
                    .operator_mode
                    .and_then(|v| ActorOperatorMode::try_from(v).ok())
                    .and_then(|m| match m {
                        ActorOperatorMode::Unspecified => None,
                        other => Some(format!("{other:?}").to_uppercase()),
                    });
            }

            // Proto3 zero-sentinel: 0 means unknown/not yet sent.
            snap.uec_balance = if state.uec_balance > 0 {
                Some(state.uec_balance)
            } else {
                None
            };
            snap.crime_stat = Some(state.crime_stat);

            let trimmed_name = state.player_name.trim();
            if !trimmed_name.is_empty() {
                snap.player_name = Some(trimmed_name.to_owned());
            }

            if let Some(loc) = state.location.as_ref() {
                snap.location_system = loc
                    .hierarchy
                    .first()
                    .map(|l| l.display_name.clone())
                    .filter(|s| !s.is_empty());
                snap.location_local = loc
                    .hierarchy
                    .last()
                    .map(|l| l.display_name.clone())
                    .filter(|s| !s.is_empty());
                snap.jurisdiction = loc
                    .jurisdiction
                    .as_ref()
                    .map(|j| j.display_name.clone())
                    .filter(|s| !s.is_empty());
                snap.armistice_zone = Some(loc.armistice_zone);
            }

            if let Some(details) = state
                .tracked_contract
                .as_ref()
                .and_then(|c| c.details.as_ref())
                .or(cached_contract)
            {
                if !details.title.is_empty() {
                    snap.tracked_contract = Some(TrackedContractWire {
                        title: details.title.clone(),
                        giver_name: (!details.giver_name.is_empty())
                            .then(|| details.giver_name.clone()),
                        objective_text: details
                            .current_objective
                            .as_ref()
                            .map(|o| o.text.clone())
                            .filter(|s| !s.is_empty()),
                        objectives_completed: details.objectives_completed,
                        objectives_total: details.objectives_total,
                        ends_at_unix_ms: details.ends_at_unix_ms,
                    });
                }
            }
        }

        snap
    }

    fn is_critical_transition(&self, next: &PlayerTelemetrySnapshot) -> bool {
        let Some(prev) = self.last_snapshot.as_ref() else {
            return true;
        };
        if prev.connection_state != next.connection_state
            || prev.life_event_sequence != next.life_event_sequence
            || prev.breathable_atmosphere != next.breathable_atmosphere
            || prev.crime_stat != next.crime_stat
            || prev.tracked_contract != next.tracked_contract
            || prev.player_name != next.player_name
        {
            return true;
        }
        health_tier(prev.health_pct) != health_tier(next.health_pct)
            || radiation_tier(prev.ambient_radiation_rate)
                != radiation_tier(next.ambient_radiation_rate)
    }
}

fn gauge_pct_quantized(g: &Gauge) -> Option<f32> {
    if g.max <= 0.0 {
        return None;
    }
    let pct = ((g.current / g.max) * 100.0).clamp(0.0, 100.0);
    Some(pct.round())
}

fn oxygen_pct_quantized(g: &Gauge) -> Option<f32> {
    // In sc.game.telemetry.v1, actor.vitals.oxygen is 0..1 blood O2 saturation.
    let ratio = if g.max > 0.0 { g.current / g.max } else { g.current };
    Some((ratio * 100.0).clamp(0.0, 100.0).round())
}

fn round_step(value: f32, step: f32) -> f32 {
    if !value.is_finite() {
        return 0.0;
    }
    (value / step).round() * step
}

fn health_tier(pct: Option<f32>) -> u8 {
    match pct {
        None => 0,
        Some(v) if v <= 10.0 => 3,
        Some(v) if v <= 25.0 => 2,
        Some(v) if v <= 50.0 => 1,
        Some(_) => 0,
    }
}

fn radiation_tier(rate: Option<f32>) -> u8 {
    match rate {
        None => 0,
        Some(v) if v >= 1.5 => 3,
        Some(v) if v >= 0.7 => 2,
        Some(v) if v >= 0.3 => 1,
        Some(_) => 0,
    }
}

fn materially_equal(a: &PlayerTelemetrySnapshot, b: &PlayerTelemetrySnapshot) -> bool {
    a.connection_state == b.connection_state
        && a.menu_open == b.menu_open
        && a.health_pct == b.health_pct
        && a.blood_oxygen_pct == b.blood_oxygen_pct
        && a.hunger_pct == b.hunger_pct
        && a.thirst_pct == b.thirst_pct
        && a.body_temp_c == b.body_temp_c
        && a.heart_rate_bpm == b.heart_rate_bpm
        && a.gravity_g == b.gravity_g
        && a.pressure_hpa == b.pressure_hpa
        && a.intoxication_level == b.intoxication_level
        && a.external_temp_c == b.external_temp_c
        && a.ambient_radiation_rate == b.ambient_radiation_rate
        && a.breathable_atmosphere == b.breathable_atmosphere
        && a.locomotion == b.locomotion
        && a.uec_balance == b.uec_balance
        && a.crime_stat == b.crime_stat
        && a.location_system == b.location_system
        && a.location_local == b.location_local
        && a.jurisdiction == b.jurisdiction
        && a.armistice_zone == b.armistice_zone
        && a.tracked_contract == b.tracked_contract
        && a.player_name == b.player_name
        && a.life_event_sequence == b.life_event_sequence
}

fn now_unix_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_millis() as i64)
}
