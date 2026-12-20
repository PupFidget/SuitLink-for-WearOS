//! Reconfigurable relay settings (`config.toml`) and DPAPI-encrypted secret storage.

use std::fs;
use std::path::{Path, PathBuf};

use rand::RngCore;
use serde::{Deserialize, Serialize};
use thiserror::Error;

use crate::dpapi::{self, DpapiError};

pub const MIN_PORT: u16 = 1024;
pub const MIN_COALESCE_MS: u64 = 100;
pub const MAX_COALESCE_MS: u64 = 5000;
pub const MIN_CLIENTS: usize = 1;
pub const MAX_CLIENTS: usize = 8;

pub fn validate_port(port: u16) -> Result<u16, String> {
    if port < MIN_PORT {
        Err(format!("Port must be between {MIN_PORT} and 65535 (got {port})."))
    } else {
        Ok(port)
    }
}

pub fn validate_coalesce_ms(ms: u64) -> Result<u64, String> {
    if !(MIN_COALESCE_MS..=MAX_COALESCE_MS).contains(&ms) {
        Err(format!(
            "Coalesce interval must be between {MIN_COALESCE_MS} and {MAX_COALESCE_MS} ms (got {ms})."
        ))
    } else {
        Ok(ms)
    }
}

pub fn validate_max_clients(count: usize) -> Result<usize, String> {
    if !(MIN_CLIENTS..=MAX_CLIENTS).contains(&count) {
        Err(format!(
            "Max clients must be between {MIN_CLIENTS} and {MAX_CLIENTS} (got {count})."
        ))
    } else {
        Ok(count)
    }
}

#[derive(Debug, Error)]
pub enum ConfigError {
    #[error("unable to locate LOCALAPPDATA directory")]
    MissingAppDataDir,
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("config TOML error: {0}")]
    TomlDe(#[from] toml::de::Error),
    #[error("config TOML serialization error: {0}")]
    TomlSer(#[from] toml::ser::Error),
    #[error("secret JSON error: {0}")]
    Json(#[from] serde_json::Error),
    #[error("DPAPI error: {0}")]
    Dpapi(#[from] DpapiError),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RelayConfig {
    /// Local Star Citizen 5.0 gRPC endpoint (loopback only).
    pub sc_addr: String,
    /// LAN port for encrypted wss:// relay connections from the Android Phone Companion.
    pub listen_port: u16,
    /// Minimum milliseconds between normal coalesced snapshots (default 500 ms = 2 Hz).
    pub coalesce_ms: u64,
    /// Optional custom Star Citizen channel directory (e.g. `C:\Program Files\Roberts Space Industries\StarCitizen\LIVE`).
    pub custom_game_dir: Option<PathBuf>,
    /// Maximum concurrent phone companion clients (default 2).
    pub max_clients: usize,
}

impl Default for RelayConfig {
    fn default() -> Self {
        Self {
            sc_addr: "127.0.0.1:2942".to_owned(),
            listen_port: 8443,
            coalesce_ms: 500,
            custom_game_dir: None,
            max_clients: 2,
        }
    }
}

/// Encrypted at rest via Windows DPAPI; never logged or serialized to `config.toml`.
#[derive(Clone, Serialize, Deserialize)]
pub struct StoredSecrets {
    /// Star Citizen Game Telemetry Passphrase (strictly stays on Windows PC).
    pub sc_passphrase: Option<String>,
    /// 32-byte hex Bearer token shared with the paired Android Phone Companion over QR/PIN.
    pub pairing_token: String,
}

impl std::fmt::Debug for StoredSecrets {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("StoredSecrets")
            .field("sc_passphrase", &self.sc_passphrase.as_ref().map(|_| "[REDACTED]"))
            .field("pairing_token", &"[REDACTED]")
            .finish()
    }
}

pub fn data_dir() -> Result<PathBuf, ConfigError> {
    let base = std::env::var_os("LOCALAPPDATA").ok_or(ConfigError::MissingAppDataDir)?;
    let dir = PathBuf::from(base).join("StarCitizenWearRelay");
    fs::create_dir_all(&dir)?;
    Ok(dir)
}

pub fn load_or_create_config(dir: &Path) -> Result<RelayConfig, ConfigError> {
    let path = dir.join("config.toml");
    if path.exists() {
        let raw = fs::read_to_string(&path)?;
        let mut cfg: RelayConfig = toml::from_str(&raw)?;
        // Enforce loopback-only CIG telemetry endpoint per security-hardening.
        if !cfg.sc_addr.starts_with("127.0.0.1:") && !cfg.sc_addr.starts_with("[::1]:") {
            cfg.sc_addr = "127.0.0.1:2942".to_owned();
        }
        if cfg.listen_port < MIN_PORT {
            cfg.listen_port = RelayConfig::default().listen_port;
        }
        cfg.coalesce_ms = cfg.coalesce_ms.clamp(MIN_COALESCE_MS, MAX_COALESCE_MS);
        cfg.max_clients = cfg.max_clients.clamp(MIN_CLIENTS, MAX_CLIENTS);
        Ok(cfg)
    } else {
        let cfg = RelayConfig::default();
        save_config(dir, &cfg)?;
        Ok(cfg)
    }
}

pub fn save_config(dir: &Path, cfg: &RelayConfig) -> Result<(), ConfigError> {
    let path = dir.join("config.toml");
    let tmp = dir.join("config.toml.tmp");
    fs::write(&tmp, toml::to_string_pretty(cfg)?)?;
    fs::rename(&tmp, &path)?;
    Ok(())
}

pub fn generate_pairing_token() -> String {
    let mut bytes = [0u8; 32];
    rand::rng().fill_bytes(&mut bytes);
    hex::encode(bytes)
}

pub fn load_or_create_secrets(dir: &Path) -> Result<StoredSecrets, ConfigError> {
    let path = dir.join("secrets.dpapi");
    if path.exists() {
        let ciphertext = fs::read(&path)?;
        let plaintext = dpapi::unprotect(&ciphertext)?;
        let secrets: StoredSecrets = serde_json::from_slice(&plaintext)?;
        Ok(secrets)
    } else {
        let secrets = StoredSecrets {
            sc_passphrase: None,
            pairing_token: generate_pairing_token(),
        };
        save_secrets(dir, &secrets)?;
        Ok(secrets)
    }
}

pub fn save_secrets(dir: &Path, secrets: &StoredSecrets) -> Result<(), ConfigError> {
    let path = dir.join("secrets.dpapi");
    let tmp = dir.join("secrets.dpapi.tmp");
    let plaintext = serde_json::to_vec(secrets)?;
    let ciphertext = dpapi::protect(&plaintext)?;
    fs::write(&tmp, &ciphertext)?;
    fs::rename(&tmp, &path)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_port_bounds() {
        assert!(validate_port(0).is_err());
        assert!(validate_port(80).is_err());
        assert!(validate_port(1023).is_err());
        assert_eq!(validate_port(1024).unwrap(), 1024);
        assert_eq!(validate_port(8443).unwrap(), 8443);
        assert_eq!(validate_port(65535).unwrap(), 65535);
    }

    #[test]
    fn validates_coalesce_bounds() {
        assert!(validate_coalesce_ms(0).is_err());
        assert!(validate_coalesce_ms(99).is_err());
        assert_eq!(validate_coalesce_ms(100).unwrap(), 100);
        assert_eq!(validate_coalesce_ms(500).unwrap(), 500);
        assert_eq!(validate_coalesce_ms(5000).unwrap(), 5000);
        assert!(validate_coalesce_ms(5001).is_err());
    }

    #[test]
    fn validates_max_clients_bounds() {
        assert!(validate_max_clients(0).is_err());
        assert_eq!(validate_max_clients(1).unwrap(), 1);
        assert_eq!(validate_max_clients(2).unwrap(), 2);
        assert_eq!(validate_max_clients(8).unwrap(), 8);
        assert!(validate_max_clients(9).is_err());
    }

    #[test]
    fn load_clamps_out_of_range_values_and_enforces_loopback() {
        let dir = std::env::temp_dir().join(format!(
            "sc_wear_relay_cfg_test_{}_{}",
            std::process::id(),
            rand::random::<u32>()
        ));
        fs::create_dir_all(&dir).unwrap();
        fs::write(
            dir.join("config.toml"),
            r#"
sc_addr = "192.168.1.50:2942"
listen_port = 443
coalesce_ms = 10
max_clients = 99
"#,
        )
        .unwrap();

        let cfg = load_or_create_config(&dir).unwrap();
        let _ = fs::remove_dir_all(&dir);

        assert_eq!(cfg.sc_addr, "127.0.0.1:2942");
        assert_eq!(cfg.listen_port, 8443);
        assert_eq!(cfg.coalesce_ms, MIN_COALESCE_MS);
        assert_eq!(cfg.max_clients, MAX_CLIENTS);
    }

    #[test]
    fn stored_secrets_debug_redacts_values() {
        let secrets = StoredSecrets {
            sc_passphrase: Some("SuperSecretPassphrase".to_owned()),
            pairing_token: "deadbeef".to_owned(),
        };
        let rendered = format!("{secrets:?}");
        assert!(!rendered.contains("SuperSecretPassphrase"));
        assert!(!rendered.contains("deadbeef"));
        assert!(rendered.contains("[REDACTED]"));
    }
}
