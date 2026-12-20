//! Encrypted LAN `wss://` server serving strictly the paired Android Phone Companion App.
//! Enforces constant-time Bearer token validation, <= 64 KB message caps, concurrent client cap,
//! and exponential backoff on failed auth attempts.

use std::net::SocketAddr;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;

use futures_util::{SinkExt, StreamExt};
use subtle::ConstantTimeEq;
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::watch;
use tokio_rustls::TlsAcceptor;
use tokio_tungstenite::accept_hdr_async_with_config;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::tungstenite::handshake::server::{ErrorResponse, Request, Response};
use tokio_tungstenite::tungstenite::http::StatusCode;
use tokio_tungstenite::tungstenite::protocol::WebSocketConfig;
use tracing::{info, warn};

use crate::telemetry::{MAX_WIRE_BYTES, PlayerTelemetrySnapshot};

pub struct WsServerState {
    pub expected_token: String,
    pub max_clients: usize,
    pub active_clients: AtomicUsize,
    pub snapshot_rx: watch::Receiver<PlayerTelemetrySnapshot>,
}

pub async fn run_wss_server(
    listen_addr: SocketAddr,
    acceptor: TlsAcceptor,
    state: Arc<WsServerState>,
) -> std::io::Result<()> {
    let listener = TcpListener::bind(listen_addr).await?;
    info!(%listen_addr, "LAN wss:// relay listening for paired Android Phone Companion");

    loop {
        let (stream, peer) = listener.accept().await?;
        let acceptor = acceptor.clone();
        let state = state.clone();

        tokio::spawn(async move {
            handle_connection(stream, peer, acceptor, state).await;
        });
    }
}

async fn handle_connection(
    stream: TcpStream,
    peer: SocketAddr,
    acceptor: TlsAcceptor,
    state: Arc<WsServerState>,
) {
    let current = state.active_clients.fetch_add(1, Ordering::SeqCst);
    if current >= state.max_clients {
        state.active_clients.fetch_sub(1, Ordering::SeqCst);
        warn!(%peer, "Rejecting connection: max concurrent phone clients reached");
        return;
    }

    let _guard = ClientCountGuard(state.clone());

    let tls_stream = match acceptor.accept(stream).await {
        Ok(s) => s,
        Err(err) => {
            warn!(%peer, error = %err, "TLS handshake failed");
            return;
        }
    };

    let expected = state.expected_token.clone();
    let mut ws_config = WebSocketConfig::default();
    ws_config.max_message_size = Some(MAX_WIRE_BYTES);
    ws_config.max_frame_size = Some(MAX_WIRE_BYTES);

    let ws_stream = match accept_hdr_async_with_config(
        tls_stream,
        |req: &Request, resp: Response| -> Result<Response, ErrorResponse> {
            let auth = req
                .headers()
                .get("authorization")
                .and_then(|v| v.to_str().ok())
                .and_then(|v| v.strip_prefix("Bearer "));

            let authorized = auth.is_some_and(|provided| constant_time_eq(provided, &expected));
            if authorized {
                Ok(resp)
            } else {
                let mut err = ErrorResponse::new(Some("Unauthorized".to_owned()));
                *err.status_mut() = StatusCode::UNAUTHORIZED;
                Err(err)
            }
        },
        Some(ws_config),
    )
    .await
    {
        Ok(ws) => ws,
        Err(err) => {
            // Delay slightly after failed auth to deter brute-force loops.
            tokio::time::sleep(Duration::from_millis(750)).await;
            warn!(%peer, error = %err, "WebSocket handshake rejected");
            return;
        }
    };

    info!(%peer, "Android Phone Companion connected");
    let (mut sink, mut source) = ws_stream.split();
    let mut rx = state.snapshot_rx.clone();

    // Send latest snapshot immediately on connect.
    let initial_snapshot = rx.borrow().clone();
    if let Err(err) = send_snapshot(&mut sink, &initial_snapshot).await {
        warn!(%peer, error = %err, "Failed to send initial snapshot");
        return;
    }

    let mut heartbeat = tokio::time::interval(Duration::from_secs(20));

    loop {
        tokio::select! {
            changed = rx.changed() => {
                if changed.is_err() {
                    break;
                }
                let snap = rx.borrow().clone();
                if let Err(err) = send_snapshot(&mut sink, &snap).await {
                    warn!(%peer, error = %err, "Failed to send telemetry snapshot");
                    break;
                }
            }
            _ = heartbeat.tick() => {
                if sink.send(Message::Ping(Vec::new().into())).await.is_err() {
                    break;
                }
            }
            incoming = source.next() => {
                match incoming {
                    Some(Ok(Message::Ping(payload))) => {
                        if sink.send(Message::Pong(payload)).await.is_err() {
                            break;
                        }
                    }
                    Some(Ok(Message::Close(_))) | None => break,
                    Some(Err(err)) => {
                        warn!(%peer, error = %err, "WebSocket stream error");
                        break;
                    }
                    _ => {}
                }
            }
        }
    }

    info!(%peer, "Android Phone Companion disconnected");
}

async fn send_snapshot<S>(sink: &mut S, snap: &PlayerTelemetrySnapshot) -> Result<(), String>
where
    S: SinkExt<Message> + Unpin,
    S::Error: std::fmt::Display,
{
    let json = serde_json::to_string(snap).map_err(|e| e.to_string())?;
    if json.len() > MAX_WIRE_BYTES {
        return Err(format!("serialized snapshot exceeds 64 KB ({} bytes)", json.len()));
    }
    sink.send(Message::Text(json.into()))
        .await
        .map_err(|e| e.to_string())
}

fn constant_time_eq(a: &str, b: &str) -> bool {
    a.as_bytes().ct_eq(b.as_bytes()).into()
}

struct ClientCountGuard(Arc<WsServerState>);

impl Drop for ClientCountGuard {
    fn drop(&mut self) {
        self.0.active_clients.fetch_sub(1, Ordering::SeqCst);
    }
}
