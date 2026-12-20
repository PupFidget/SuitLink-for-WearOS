//! Safe Star Citizen `USER.cfg` passphrase auto-discovery and validation.
//! Never inspects process memory; only checks regular `USER.cfg` files with symlink/reparse guards.

use std::fs;
use std::path::{Path, PathBuf};

use sc_telemetry_client::Passphrase;

const DEFAULT_CHANNELS: &[&str] = &["LIVE", "PTU", "EPTU", "TECH-PREVIEW"];
const DEFAULT_INSTALL_ROOTS: &[&str] = &[
    r"C:\Program Files\Roberts Space Industries\StarCitizen",
    r"D:\Program Files\Roberts Space Industries\StarCitizen",
    r"E:\Program Files\Roberts Space Industries\StarCitizen",
    r"F:\Program Files\Roberts Space Industries\StarCitizen",
    r"C:\Games\Roberts Space Industries\StarCitizen",
    r"D:\Games\Roberts Space Industries\StarCitizen",
];

#[derive(Debug, Clone)]
pub struct DiscoveredPassphrase {
    #[allow(dead_code)]
    pub passphrase: Passphrase,
    pub raw_value: String,
    pub source_channel: String,
}

/// Attempts to locate `server.game.telemetry.passphrase` inside a Star Citizen `USER.cfg`.
pub fn auto_discover_passphrase(custom_game_dir: Option<&Path>) -> Option<DiscoveredPassphrase> {
    let mut candidates: Vec<(String, PathBuf)> = Vec::new();

    if let Some(dir) = custom_game_dir {
        candidates.push(("CUSTOM".to_owned(), dir.to_path_buf()));
    }

    for root in DEFAULT_INSTALL_ROOTS {
        let root_path = Path::new(root);
        if !is_safe_regular_dir(root_path) {
            continue;
        }
        for channel in DEFAULT_CHANNELS {
            candidates.push(((*channel).to_owned(), root_path.join(channel)));
        }
    }

    for (label, channel_dir) in candidates {
        if !is_safe_regular_dir(&channel_dir) {
            continue;
        }
        let user_cfg = channel_dir.join("USER.cfg");
        if !is_safe_regular_user_cfg(&channel_dir, &user_cfg) {
            continue;
        }
        if let Ok(contents) = fs::read_to_string(&user_cfg) {
            if let Some(raw) = parse_passphrase_from_user_cfg(&contents) {
                if let Ok(Some(parsed)) = Passphrase::parse(&raw) {
                    return Some(DiscoveredPassphrase {
                        passphrase: parsed,
                        raw_value: raw.trim().to_owned(),
                        source_channel: label,
                    });
                }
            }
        }
    }

    None
}

/// Parses `server.game.telemetry.passphrase = <value>` or space-separated console syntax.
pub fn parse_passphrase_from_user_cfg(contents: &str) -> Option<String> {
    for line in contents.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with("--") || trimmed.starts_with('#') || trimmed.starts_with(';') {
            continue;
        }
        let without_comment = trimmed
            .split("--")
            .next()
            .unwrap_or(trimmed)
            .trim();

        let Some(rest) = without_comment
            .strip_prefix("server.game.telemetry.passphrase")
            .or_else(|| {
                // Case-insensitive match on CVar key
                let lower = without_comment.to_ascii_lowercase();
                if lower.starts_with("server.game.telemetry.passphrase") {
                    Some(&without_comment["server.game.telemetry.passphrase".len()..])
                } else {
                    None
                }
            })
        else {
            continue;
        };

        let value = rest.trim_start();
        let value = if let Some(after_eq) = value.strip_prefix('=') {
            after_eq.trim()
        } else if rest.starts_with(char::is_whitespace) {
            value.trim()
        } else {
            continue;
        };

        let unquoted = value.trim_matches('"').trim();
        if !unquoted.is_empty() {
            return Some(unquoted.to_owned());
        }
    }
    None
}

fn is_safe_regular_dir(path: &Path) -> bool {
    match fs::symlink_metadata(path) {
        Ok(meta) => meta.is_dir() && !meta.file_type().is_symlink(),
        Err(_) => false,
    }
}

fn is_safe_regular_user_cfg(expected_parent: &Path, path: &Path) -> bool {
    // Enforce exact filename `USER.cfg` (case-insensitive on Windows, never USER.cfg.txt).
    let Some(name) = path.file_name().and_then(|n| n.to_str()) else {
        return false;
    };
    if !name.eq_ignore_ascii_case("USER.cfg") {
        return false;
    }
    let Ok(meta) = fs::symlink_metadata(path) else {
        return false;
    };
    if !meta.is_file() || meta.file_type().is_symlink() {
        return false;
    }
    // Verify canonical path stays inside the expected parent directory (blocks reparse escapes).
    match (fs::canonicalize(expected_parent), fs::canonicalize(path)) {
        (Ok(parent_canon), Ok(file_canon)) => file_canon.starts_with(&parent_canon),
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::parse_passphrase_from_user_cfg;

    #[test]
    fn parses_equals_and_whitespace_cvar() {
        let cfg = r#"
            -- Telemetry config
            server.game.telemetry.enabled = 1
            server.game.telemetry.passphrase = MySecret_123
        "#;
        assert_eq!(parse_passphrase_from_user_cfg(cfg).as_deref(), Some("MySecret_123"));

        let cfg2 = "server.game.telemetry.passphrase \"AnotherPass!\"";
        assert_eq!(parse_passphrase_from_user_cfg(cfg2).as_deref(), Some("AnotherPass!"));
    }

    #[test]
    fn ignores_comments_and_empty_passphrase() {
        let cfg = "-- server.game.telemetry.passphrase = Ignored\nserver.game.telemetry.passphrase =   ";
        assert_eq!(parse_passphrase_from_user_cfg(cfg), None);
    }
}
