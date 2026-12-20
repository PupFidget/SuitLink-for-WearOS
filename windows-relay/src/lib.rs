//! Shared library surface of `sc-wear-relay` (used by `src/main.rs` and dev-only QA examples).

pub mod config;
pub mod dpapi;
pub mod passphrase;
pub mod telemetry;
pub mod tls;
pub mod ws_server;
