//! Self-signed LAN TLS certificate generation (with DPAPI-protected private key)
//! and SHA-256 fingerprint computation for pinning in the Android Phone Companion App.

use std::fs;
use std::io::BufReader;
use std::path::Path;
use std::sync::Arc;

use rcgen::{CertificateParams, DnType, KeyPair, SanType};
use rustls::ServerConfig;
use rustls::pki_types::{CertificateDer, PrivateKeyDer};
use sha2::{Digest, Sha256};
use thiserror::Error;
use tokio_rustls::TlsAcceptor;

use crate::dpapi::{self, DpapiError};

#[derive(Debug, Error)]
pub enum TlsError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("DPAPI error: {0}")]
    Dpapi(#[from] DpapiError),
    #[error("certificate generation error: {0}")]
    Rcgen(#[from] rcgen::Error),
    #[error("TLS config error: {0}")]
    Rustls(#[from] rustls::Error),
    #[error("missing certificate or private key in stored PEM")]
    InvalidPem,
}

pub struct RelayTls {
    pub acceptor: TlsAcceptor,
    pub cert_sha256_hex: String,
}

pub fn load_or_create_tls(dir: &Path, lan_ip: Option<std::net::IpAddr>) -> Result<RelayTls, TlsError> {
    let cert_path = dir.join("relay-cert.pem");
    let key_path = dir.join("relay-key.dpapi");

    let (cert_pem, key_pem) = if cert_path.exists() && key_path.exists() {
        let cert_pem = fs::read(&cert_path)?;
        let key_enc = fs::read(&key_path)?;
        let key_pem = dpapi::unprotect(&key_enc)?;
        (cert_pem, key_pem)
    } else {
        generate_and_save_tls(&cert_path, &key_path, lan_ip)?
    };

    build_relay_tls(&cert_pem, &key_pem)
}

/// Generates a fresh self-signed TLS certificate and DPAPI-protected private key,
/// replacing the existing files atomically. Paired phones must re-pair to pin the new SHA-256.
pub fn rotate_tls(dir: &Path, lan_ip: Option<std::net::IpAddr>) -> Result<RelayTls, TlsError> {
    let cert_path = dir.join("relay-cert.pem");
    let key_path = dir.join("relay-key.dpapi");
    let (cert_pem, key_pem) = generate_and_save_tls(&cert_path, &key_path, lan_ip)?;
    build_relay_tls(&cert_pem, &key_pem)
}

fn generate_and_save_tls(
    cert_path: &Path,
    key_path: &Path,
    lan_ip: Option<std::net::IpAddr>,
) -> Result<(Vec<u8>, Vec<u8>), TlsError> {
    let mut params = CertificateParams::new(vec!["localhost".to_owned()])?;
    params
        .distinguished_name
        .push(DnType::CommonName, "Unofficial SC Wear Relay");
    params
        .subject_alt_names
        .push(SanType::IpAddress(std::net::IpAddr::V4(std::net::Ipv4Addr::LOCALHOST)));
    if let Some(ip) = lan_ip {
        params.subject_alt_names.push(SanType::IpAddress(ip));
    }

    let key_pair = KeyPair::generate()?;
    let cert = params.self_signed(&key_pair)?;
    let cert_pem = cert.pem().into_bytes();
    let key_pem = key_pair.serialize_pem().into_bytes();

    let cert_tmp = cert_path.with_extension("pem.tmp");
    fs::write(&cert_tmp, &cert_pem)?;
    fs::rename(&cert_tmp, cert_path)?;

    let key_enc = dpapi::protect(&key_pem)?;
    let key_tmp = key_path.with_extension("dpapi.tmp");
    fs::write(&key_tmp, &key_enc)?;
    fs::rename(&key_tmp, key_path)?;

    Ok((cert_pem, key_pem))
}

fn build_relay_tls(cert_pem: &[u8], key_pem: &[u8]) -> Result<RelayTls, TlsError> {
    let certs: Vec<CertificateDer<'static>> = rustls_pemfile::certs(&mut BufReader::new(cert_pem))
        .collect::<Result<Vec<_>, _>>()?;
    let leaf = certs.first().ok_or(TlsError::InvalidPem)?;

    let mut hasher = Sha256::new();
    hasher.update(leaf.as_ref());
    let cert_sha256_hex = hex::encode(hasher.finalize());

    let key: PrivateKeyDer<'static> =
        rustls_pemfile::private_key(&mut BufReader::new(key_pem))?
            .ok_or(TlsError::InvalidPem)?;

    let server_config = ServerConfig::builder_with_provider(Arc::new(
        rustls::crypto::ring::default_provider(),
    ))
    .with_safe_default_protocol_versions()?
    .with_no_client_auth()
    .with_single_cert(certs, key)?;

    Ok(RelayTls {
        acceptor: TlsAcceptor::from(Arc::new(server_config)),
        cert_sha256_hex,
    })
}
