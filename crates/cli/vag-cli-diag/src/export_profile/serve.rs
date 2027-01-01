//! Tokenized in-memory LAN HTTP/1.1 server for `vagcan export-profile --qr`.
//!
//! Serves strictly one in-memory `.vagprofile` bundle on `/p/<VIN>?t=<6-hex>` (also
//! accepting the legacy `/profile/<VIN>?t=<6-hex>` path), validating a per-run CSPRNG
//! token in constant time, exposing the bundle's SHA-256 digest via the `X-Vagcan-Sha256`
//! response header, and staying open across multiple downloads until Ctrl-C (`SIGINT`) or
//! explicit shutdown. Zero filesystem reads or writes.

use std::net::{IpAddr, Ipv4Addr, SocketAddr, UdpSocket};
use std::sync::Arc;
use std::sync::atomic::{AtomicU32, Ordering};
use std::time::Duration;

use anyhow::{Context, Result};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{Semaphore, oneshot};
use tokio::task::JoinHandle;
use vag_cli_core::report::Advice as _;

/// Compact HTTP path prefix advertised by the transfer server (`/p/<VIN>`) so LAN URLs
/// stay within QR Version 3 (29×29 modules at low error correction).
const PROFILE_PATH_PREFIX: &str = "/p/";

/// Legacy HTTP path prefix still accepted by the server (`/profile/<VIN>`).
const LEGACY_PROFILE_PATH_PREFIX: &str = "/profile/";

/// Maximum accepted HTTP request head size (16 KiB, matching `dash/edit.rs`).
const MAX_HEAD: usize = 16 * 1024;

/// Per-connection request read timeout.
const READ_FOR: Duration = Duration::from_secs(10);

/// Per-connection response write timeout.
const WRITE_FOR: Duration = Duration::from_secs(10);

/// Maximum concurrent client connections accepted by the transfer server.
const MAX_CONCURRENT_CONNS: usize = 16;

/// Lock out further token guesses after this many invalid-token attempts in one run.
const MAX_INVALID_TOKEN_ATTEMPTS: u32 = 32;

/// Running LAN HTTP transfer server metadata.
#[derive(Debug, Clone)]
pub struct ServerHandle {
	pub url: String,
	pub bind_addr: SocketAddr,
	pub advertised_host: Ipv4Addr,
}

/// Returns `true` when `ip` is a routable local-network IPv4 address (RFC 1918 private or
/// RFC 6598 shared space) suitable for auto-detected phone-to-laptop LAN transfers.
///
/// Rejects public IPv4, loopback, unspecified, link-local (`169.254.0.0/16`), multicast,
/// broadcast, and RFC 2544 benchmark / TUN FakeIP ranges (`198.18.0.0/15`).
fn is_usable_lan_ipv4(ip: Ipv4Addr) -> bool {
	ip.is_private() || is_cgnat_ipv4(ip)
}

/// Returns `true` when `ip` is allowed as an explicit `--host` transfer address
/// (matches Android `QrImportUrl.isAllowedLanIpv4`: RFC 1918, RFC 6598, link-local, or loopback).
fn is_allowed_host_ipv4(ip: Ipv4Addr) -> bool {
	ip.is_private() || is_cgnat_ipv4(ip) || ip.is_link_local() || ip.is_loopback()
}

/// Returns `true` for RFC 6598 Shared Address Space (`100.64.0.0/10`).
fn is_cgnat_ipv4(ip: Ipv4Addr) -> bool {
	let [o0, o1, ..] = ip.octets();
	o0 == 100 && (64..=127).contains(&o1)
}

fn probe_route_ipv4(target: &str) -> Option<Ipv4Addr> {
	let socket = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)).ok()?;
	socket.connect(target).ok()?;
	let IpAddr::V4(ip) = socket.local_addr().ok()?.ip() else {
		return None;
	};
	is_usable_lan_ipv4(ip).then_some(ip)
}

/// Detect the host's primary non-loopback LAN IPv4 address via OS routing-table lookups.
///
/// `UdpSocket::connect` queries kernel routing without sending any network packet.
/// Probes RFC 1918 private destinations first so VPN/TUN default routes (such as
/// `198.18.0.1` in `198.18.0.0/15`) do not shadow the local Wi-Fi/Ethernet interface,
/// falling back to RFC 6598 shared space (`100.64.0.0/10`) and then the default route.
pub fn detect_lan_ipv4() -> Option<Ipv4Addr> {
	// 1. Prefer an RFC 1918 LAN interface (Wi-Fi / Ethernet).
	const LAN_PROBES: [&str; 4] = ["192.168.1.1:80", "10.255.255.255:80", "172.16.0.1:80", "10.0.0.1:80"];
	for target in LAN_PROBES {
		if let Some(ip) = probe_route_ipv4(target)
			&& ip.is_private()
		{
			return Some(ip);
		}
	}

	// 2. Fall back to an RFC 6598 shared-space peer address if no RFC 1918 LAN route matched.
	if let Some(ip) = probe_route_ipv4("100.64.0.1:80")
		&& (ip.is_private() || is_cgnat_ipv4(ip))
	{
		return Some(ip);
	}

	// 3. Last resort: default route, still filtering out RFC 2544 TUN (198.18.0.0/15) etc.
	probe_route_ipv4("192.0.2.1:80")
}

/// Resolve the advertised IPv4 host from `--host <IP>` or OS routing-table auto-detection.
pub fn resolve_host(explicit: Option<&str>) -> Result<Ipv4Addr> {
	match explicit {
		Some(raw) => {
			let ip: Ipv4Addr = raw.trim().parse().map_err(|_| {
				anyhow::anyhow!("--host {raw:?} is not a valid IPv4 address")
					.help("pass a local IPv4 address, e.g. `vagcan export-profile --qr --host 192.168.1.10`")
			})?;
			if ip.is_unspecified() {
				return Err(
					anyhow::anyhow!("--host must be a reachable IPv4 address, not 0.0.0.0")
						.help("pass your computer's LAN IPv4 address, e.g. `vagcan export-profile --qr --host 192.168.1.10`"),
				);
			}
			if !is_allowed_host_ipv4(ip) {
				return Err(
					anyhow::anyhow!("--host {ip} is not a local network IPv4 address")
						.help("pass a private (RFC 1918), shared (100.64.0.0/10), link-local, or loopback IPv4 address"),
				);
			}
			Ok(ip)
		}
		None => detect_lan_ipv4().ok_or_else(|| {
			anyhow::anyhow!("could not detect a local network IPv4 address")
				.help("pass your LAN IP explicitly: `vagcan export-profile <VIN> --qr --host <IP>`")
		}),
	}
}

/// Generate a fresh per-run 24-bit CSPRNG token encoded as 6 lowercase hex characters.
fn generate_token() -> Result<String> {
	let mut bytes = [0u8; 3];
	getrandom::fill(&mut bytes).map_err(|e| anyhow::anyhow!("no random bytes from the system for the transfer token: {e}"))?;
	Ok(bytes.iter().map(|b| format!("{b:02x}")).collect())
}

/// Compare two secret byte slices in constant time with respect to differing byte positions.
fn same_secret(a: &[u8], b: &[u8]) -> bool {
	a.len() == b.len() && a.iter().zip(b).fold(0u8, |d, (x, y)| d | (x ^ y)) == 0
}

struct ServerState {
	vin: String,
	bundle: Arc<Vec<u8>>,
	sha256: String,
	token: String,
	failed_tokens: AtomicU32,
}

/// Start the tokenized in-memory HTTP/1.1 transfer server.
///
/// Binds directly to `(host, port)` so the cleartext transfer server is never exposed on
/// unrelated or public network interfaces. The returned task keeps serving multiple downloads
/// until the returned `oneshot::Sender<()>` fires or is dropped.
pub async fn start(
	vin: String,
	bundle: Arc<Vec<u8>>,
	sha256: String,
	host: Ipv4Addr,
	port: u16,
) -> Result<(ServerHandle, JoinHandle<()>, oneshot::Sender<()>)> {
	let token = generate_token()?;
	let listener = TcpListener::bind((host, port))
		.await
		.with_context(|| format!("could not listen on {host}:{port}"))?;
	let bind_addr = listener.local_addr()?;
	let actual_port = bind_addr.port();
	let url = format!("http://{host}:{actual_port}{PROFILE_PATH_PREFIX}{vin}?t={token}");

	let state = Arc::new(ServerState {
		vin,
		bundle,
		sha256,
		token,
		failed_tokens: AtomicU32::new(0),
	});
	let conn_limit = Arc::new(Semaphore::new(MAX_CONCURRENT_CONNS));
	let (shutdown_tx, mut shutdown_rx) = oneshot::channel::<()>();

	let task = tokio::spawn(async move {
		loop {
			tokio::select! {
				_ = &mut shutdown_rx => break,
				accepted = listener.accept() => {
					let Ok((stream, peer)) = accepted else {
						continue;
					};
					let Ok(permit) = Arc::clone(&conn_limit).try_acquire_owned() else {
						drop(stream);
						continue;
					};
					let state = Arc::clone(&state);
					tokio::spawn(async move {
						let _permit = permit;
						handle_connection(stream, peer, state).await;
					});
				}
			}
		}
	});

	Ok((
		ServerHandle {
			url,
			bind_addr,
			advertised_host: host,
		},
		task,
		shutdown_tx,
	))
}

struct ParsedRequest<'a> {
	method: &'a str,
	path: &'a str,
	query: Option<&'a str>,
	client_name: Option<String>,
	malformed: bool,
}

impl<'a> ParsedRequest<'a> {
	fn parse(head: &'a str) -> ParsedRequest<'a> {
		let mut lines = head.split("\r\n");
		let request_line = lines.next().unwrap_or_default();
		let mut parts = request_line.split(' ');
		let method = parts.next().unwrap_or_default();
		let target = parts.next().unwrap_or_default();
		let version = parts.next().unwrap_or_default();
		let extra = parts.next();

		let mut malformed = method.is_empty() || target.is_empty() || !version.starts_with("HTTP/") || extra.is_some();
		let mut client_name = None;

		for line in lines.filter(|l| !l.is_empty()) {
			match line.split_once(':') {
				// RFC 9110 §5.6.2 token field-name; RFC 9112 §5.1 forbids whitespace before ':'.
				Some((k, v)) if !k.is_empty() && k.bytes().all(|b| b.is_ascii_alphanumeric() || b"!#$%&'*+-.^_`|~".contains(&b)) => {
					if k.eq_ignore_ascii_case("X-Vagcan-Client") {
						let clean: String = v.trim().chars().filter(|c| c.is_ascii_graphic() || *c == ' ').take(64).collect();
						let clean = clean.trim();
						if !clean.is_empty() {
							client_name = Some(clean.to_string());
						}
					}
				}
				_ => malformed = true,
			}
		}

		let without_fragment = target.split('#').next().unwrap_or_default();
		let (path, query) = match without_fragment.split_once('?') {
			Some((p, q)) => (p, Some(q)),
			None => (without_fragment, None),
		};

		ParsedRequest {
			method,
			path,
			query,
			client_name,
			malformed,
		}
	}
}

/// Extract a unique `t` query parameter; rejects missing or duplicate `t=` parameters.
fn extract_unique_token(query: Option<&str>) -> Option<&str> {
	let query = query?;
	let mut found = None;
	for pair in query.split('&') {
		if pair.is_empty() {
			continue;
		}
		if let Some((k, v)) = pair.split_once('=')
			&& k == "t"
		{
			if found.is_some() {
				return None;
			}
			found = Some(v);
		}
	}
	found
}

enum Reply {
	Bundle {
		vin: String,
		sha256: String,
		bundle: Arc<Vec<u8>>,
		head_only: bool,
	},
	Error {
		status: u16,
		reason: &'static str,
		allow: Option<&'static str>,
		body: &'static str,
	},
}

impl Reply {
	fn status(&self) -> (u16, &'static str) {
		match self {
			Reply::Bundle { .. } => (200, "OK"),
			Reply::Error { status, reason, .. } => (*status, *reason),
		}
	}

	async fn write_to(&self, stream: &mut TcpStream) -> std::io::Result<Option<usize>> {
		match self {
			Reply::Bundle {
				vin,
				sha256,
				bundle,
				head_only,
			} => {
				let len = bundle.len();
				let head = format!(
					"HTTP/1.1 200 OK\r\n\
					 Content-Type: application/gzip\r\n\
					 Content-Disposition: attachment; filename=\"{vin}.vagprofile\"\r\n\
					 Content-Length: {len}\r\n\
					 X-Vagcan-Sha256: {sha256}\r\n\
					 X-Content-Type-Options: nosniff\r\n\
					 Cache-Control: no-store\r\n\
					 Connection: close\r\n\
					 \r\n"
				);
				stream.write_all(head.as_bytes()).await?;
				if !*head_only {
					stream.write_all(bundle).await?;
				}
				stream.shutdown().await?;
				Ok((!*head_only).then_some(len))
			}
			Reply::Error { status, reason, allow, body } => {
				let allow_line = allow.map(|a| format!("Allow: {a}\r\n")).unwrap_or_default();
				let bytes = format!(
					"HTTP/1.1 {status} {reason}\r\n\
					 {allow_line}\
					 Content-Type: text/plain; charset=utf-8\r\n\
					 Content-Length: {}\r\n\
					 X-Content-Type-Options: nosniff\r\n\
					 Cache-Control: no-store\r\n\
					 Connection: close\r\n\
					 \r\n\
					 {body}",
					body.len()
				);
				stream.write_all(bytes.as_bytes()).await?;
				stream.shutdown().await?;
				Ok(None)
			}
		}
	}
}

/// Read one HTTP request head up to `\r\n\r\n`, returning `Ok(None)` when larger than [`MAX_HEAD`].
async fn read_head(stream: &mut TcpStream) -> std::result::Result<Option<String>, ()> {
	let mut got = Vec::new();
	let mut buf = [0u8; 4096];
	let end = loop {
		if let Some(at) = got.windows(4).position(|w| w == b"\r\n\r\n") {
			break at;
		}
		if got.len() >= MAX_HEAD {
			return Ok(None);
		}
		match stream.read(&mut buf).await {
			Ok(0) | Err(_) => return Err(()),
			Ok(n) => got.extend_from_slice(&buf[..n]),
		}
	};
	if end >= MAX_HEAD {
		return Ok(None);
	}
	Ok(Some(String::from_utf8_lossy(&got[..end + 4]).into_owned()))
}

fn respond(state: &ServerState, head: &str) -> (String, String, Option<String>, Reply) {
	let req = ParsedRequest::parse(head);
	let method = req.method.to_string();
	let path = req.path.to_string();
	let client_name = req.client_name;

	if req.malformed {
		return (
			method,
			path,
			client_name,
			Reply::Error {
				status: 400,
				reason: "Bad Request",
				allow: None,
				body: "bad request\n",
			},
		);
	}
	if req.method != "GET" && req.method != "HEAD" {
		return (
			method,
			path,
			client_name,
			Reply::Error {
				status: 405,
				reason: "Method Not Allowed",
				allow: Some("GET, HEAD"),
				body: "method not allowed\n",
			},
		);
	}
	let expected_path = format!("{PROFILE_PATH_PREFIX}{}", state.vin);
	let legacy_path = format!("{LEGACY_PROFILE_PATH_PREFIX}{}", state.vin);
	if req.path != expected_path && req.path != legacy_path {
		return (
			method,
			path,
			client_name,
			Reply::Error {
				status: 404,
				reason: "Not Found",
				allow: None,
				body: "not found\n",
			},
		);
	}
	if state.failed_tokens.load(Ordering::Relaxed) >= MAX_INVALID_TOKEN_ATTEMPTS {
		return (
			method,
			path,
			client_name,
			Reply::Error {
				status: 429,
				reason: "Too Many Requests",
				allow: None,
				body: "too many invalid token attempts; restart export-profile --qr\n",
			},
		);
	}
	let valid_token = extract_unique_token(req.query).is_some_and(|t| same_secret(t.as_bytes(), state.token.as_bytes()));
	if !valid_token {
		state.failed_tokens.fetch_add(1, Ordering::Relaxed);
		return (
			method,
			path,
			client_name,
			Reply::Error {
				status: 403,
				reason: "Forbidden",
				allow: None,
				body: "forbidden\n",
			},
		);
	}
	(
		method,
		path,
		client_name,
		Reply::Bundle {
			vin: state.vin.clone(),
			sha256: state.sha256.clone(),
			bundle: Arc::clone(&state.bundle),
			head_only: req.method == "HEAD",
		},
	)
}

async fn handle_connection(mut stream: TcpStream, peer: SocketAddr, state: Arc<ServerState>) {
	let (method, path, client_name, reply) = match tokio::time::timeout(READ_FOR, read_head(&mut stream)).await {
		Ok(Ok(Some(head))) => respond(&state, &head),
		Ok(Ok(None)) => (
			String::new(),
			String::new(),
			None,
			Reply::Error {
				status: 431,
				reason: "Request Header Fields Too Large",
				allow: None,
				body: "request header fields too large\n",
			},
		),
		_ => return,
	};

	let (status, reason) = reply.status();
	let safe_method: String = method.chars().filter(|c| c.is_ascii_graphic()).take(16).collect();
	let safe_path: String = path.chars().filter(|c| c.is_ascii_graphic()).take(128).collect();
	// Security hygiene: never log the query string (which holds the secret `?t=` token).
	vag_cli_core::wire!("{safe_method} {safe_path} -> {status} {reason} ({})", peer.ip());

	if let Ok(Ok(Some(sent_bytes))) = tokio::time::timeout(WRITE_FOR, reply.write_to(&mut stream)).await {
		vag_cli_core::wire!("transferred {sent_bytes} bytes to {}", peer.ip());
		match client_name {
			Some(client) => vag_cli_core::say!("sent {} to {client} ({})", state.vin, peer.ip()),
			None => vag_cli_core::say!("sent {} to {}", state.vin, peer.ip()),
		}
	}
}

#[cfg(test)]
mod tests {
	use std::collections::BTreeMap;

	use super::*;
	use vag_data_profile::{CarProfile, ProfileSource, SCHEMA_VERSION, SourceKind, UnitProfile, decode_bundle, encode_bundle};

	fn sample_bundle() -> (CarProfile, Vec<u8>, String) {
		let profile = CarProfile {
			schema_version: SCHEMA_VERSION,
			vin: "SIMVIN00000000001".to_string(),
			exported_at: "2026-12-31T13:30:00Z".to_string(),
			source: ProfileSource {
				kind: SourceKind::Odis,
				project: Some("SIM00".to_string()),
				fault_language: Some("en".to_string()),
			},
			language: "en".to_string(),
			units: vec![UnitProfile {
				request_id: 0x7E0,
				response_id: 0x7E8,
				number: Some(0x01),
				name: Some("Engine".to_string()),
				part_number: Some("SIM906000A".to_string()),
				odx_name: Some("EV_SimEngine".to_string()),
				odx_version: Some("001001".to_string()),
				component: Some("SIM ENGINE".to_string()),
				channels: Vec::new(),
				dtcs: BTreeMap::new(),
			}],
			dash: None,
		};
		let (bytes, sha256) = encode_bundle(&profile).unwrap();
		(profile, bytes, sha256)
	}

	async fn send_raw(addr: SocketAddr, req: &[u8]) -> (String, Vec<u8>) {
		let mut stream = TcpStream::connect(addr).await.expect("connect");
		if let Err(e) = stream.write_all(req).await {
			assert!(
				matches!(e.kind(), std::io::ErrorKind::BrokenPipe | std::io::ErrorKind::ConnectionReset),
				"write: {e}"
			);
		}
		let mut resp = Vec::new();
		let mut buf = [0u8; 4096];
		loop {
			match stream.read(&mut buf).await {
				Ok(0) => break,
				Ok(n) => resp.extend_from_slice(&buf[..n]),
				// On macOS/BSD, closing a server socket early (e.g. 431 before reading the rest of
				// an oversized header) sends TCP RST after the 431 response bytes.
				Err(e) if e.kind() == std::io::ErrorKind::ConnectionReset && !resp.is_empty() => break,
				Err(e) => panic!("read: {e}"),
			}
		}
		let split = resp.windows(4).position(|w| w == b"\r\n\r\n").expect("valid HTTP response head");
		let head = String::from_utf8_lossy(&resp[..split]).into_owned();
		let body = resp[split + 4..].to_vec();
		(head, body)
	}

	fn query_path(url: &str) -> &str {
		let rest = url.strip_prefix("http://").expect("http url");
		let idx = rest.find('/').expect("path slash");
		&rest[idx..]
	}

	#[tokio::test]
	async fn valid_get_head_and_multi_download_persistence() {
		let (profile, bytes, sha256) = sample_bundle();
		let (handle, task, shutdown) = start(profile.vin.clone(), Arc::new(bytes.clone()), sha256.clone(), Ipv4Addr::LOCALHOST, 0)
			.await
			.expect("server starts");

		assert!(handle.bind_addr.ip().is_loopback());
		assert!(
			handle
				.url
				.starts_with(&format!("http://127.0.0.1:{}/p/SIMVIN00000000001?t=", handle.bind_addr.port()))
		);
		assert!(!handle.url.contains("sha256="), "sha256 belongs in X-Vagcan-Sha256 header, not URL");

		let target = query_path(&handle.url);
		let get_req = format!("GET {target} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");

		// Download twice in sequence: server MUST stay open across multiple downloads (D-04).
		for attempt in 1..=2 {
			let (head, body) = send_raw(handle.bind_addr, get_req.as_bytes()).await;
			assert!(head.starts_with("HTTP/1.1 200 OK\r\n"), "attempt {attempt}: {head}");
			assert!(head.contains("Content-Type: application/gzip\r\n"), "{head}");
			assert!(
				head.contains("Content-Disposition: attachment; filename=\"SIMVIN00000000001.vagprofile\"\r\n"),
				"{head}"
			);
			assert!(head.contains(&format!("Content-Length: {}\r\n", bytes.len())), "{head}");
			assert!(head.contains(&format!("X-Vagcan-Sha256: {sha256}\r\n")), "{head}");
			assert!(head.contains("X-Content-Type-Options: nosniff\r\n"), "{head}");
			assert!(head.contains("Cache-Control: no-store\r\n"), "{head}");
			assert_eq!(body, bytes);
			let decoded = decode_bundle(&body, Some(&sha256)).expect("bundle decodes");
			assert_eq!(decoded, profile);
		}

		// HEAD returns 200 OK with matching Content-Length and empty body.
		let head_req = format!("HEAD {target} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
		let (head, body) = send_raw(handle.bind_addr, head_req.as_bytes()).await;
		assert!(head.starts_with("HTTP/1.1 200 OK\r\n"), "{head}");
		assert!(head.contains(&format!("Content-Length: {}\r\n", bytes.len())), "{head}");
		assert!(head.contains(&format!("X-Vagcan-Sha256: {sha256}\r\n")), "{head}");
		assert!(body.is_empty(), "HEAD body must be empty");

		// Legacy `/profile/<VIN>` alias also returns 200 OK with the same token.
		let legacy_target = target.replacen("/p/", "/profile/", 1);
		let legacy_req = format!("HEAD {legacy_target} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
		let (head, _) = send_raw(handle.bind_addr, legacy_req.as_bytes()).await;
		assert!(head.starts_with("HTTP/1.1 200 OK\r\n"), "legacy path: {head}");

		// Clean shutdown terminates accept loop promptly.
		let _ = shutdown.send(());
		tokio::time::timeout(Duration::from_secs(2), task)
			.await
			.expect("server shuts down promptly")
			.expect("server task clean exit");
	}

	#[tokio::test]
	async fn security_and_error_responses_enforce_token_path_method_and_head_limits() {
		let (profile, bytes, sha256) = sample_bundle();
		let (handle, task, shutdown) = start(profile.vin.clone(), Arc::new(bytes.clone()), sha256.clone(), Ipv4Addr::LOCALHOST, 0)
			.await
			.expect("server starts");

		let token = handle.url.split("?t=").nth(1).unwrap().split('&').next().unwrap().to_string();
		assert_eq!(token.len(), 6);
		assert!(token.bytes().all(|b| b.is_ascii_hexdigit()));

		let path = "/p/SIMVIN00000000001";

		// Missing token -> 403 Forbidden (never bundle bytes)
		let (head, body) = send_raw(handle.bind_addr, format!("GET {path} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").as_bytes()).await;
		assert!(head.starts_with("HTTP/1.1 403 Forbidden\r\n"), "{head}");
		assert_ne!(body, bytes);

		// Wrong token -> 403 Forbidden
		let wrong_token = if token == "000000" { "ffffff" } else { "000000" };
		let (head, body) = send_raw(
			handle.bind_addr,
			format!("GET {path}?t={wrong_token} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").as_bytes(),
		)
		.await;
		assert!(head.starts_with("HTTP/1.1 403 Forbidden\r\n"), "{head}");
		assert_ne!(body, bytes);

		// Duplicate `t=` param -> 403 Forbidden even if one matches
		let dup_req = format!("GET {path}?t={token}&t={token} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
		let (head, body) = send_raw(handle.bind_addr, dup_req.as_bytes()).await;
		assert!(head.starts_with("HTTP/1.1 403 Forbidden\r\n"), "{head}");
		assert_ne!(body, bytes);

		// Wrong paths -> 404 Not Found
		for wrong_path in [
			"/",
			"/etc/passwd",
			"/p/",
			"/p/OTHERVIN",
			"/p/SIMVIN00000000001/extra",
			"/profile/",
			"/profile/OTHERVIN",
			"/profile/SIMVIN00000000001/extra",
		] {
			let req = format!("GET {wrong_path}?t={token} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
			let (head, body) = send_raw(handle.bind_addr, req.as_bytes()).await;
			assert!(head.starts_with("HTTP/1.1 404 Not Found\r\n"), "{wrong_path}: {head}");
			assert_ne!(body, bytes);
		}

		// Non-GET/HEAD methods -> 405 Method Not Allowed with Allow: GET, HEAD
		for method in ["POST", "PUT", "DELETE"] {
			let req = format!("{method} {path}?t={token} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
			let (head, _) = send_raw(handle.bind_addr, req.as_bytes()).await;
			assert!(head.starts_with("HTTP/1.1 405 Method Not Allowed\r\n"), "{method}: {head}");
			assert!(head.contains("Allow: GET, HEAD\r\n"), "{method}: {head}");
		}

		// Malformed header (space before colon) -> 400 Bad Request
		let bad_hdr = format!("GET {path}?t={token} HTTP/1.1\r\nHost : 127.0.0.1\r\n\r\n");
		let (head, _) = send_raw(handle.bind_addr, bad_hdr.as_bytes()).await;
		assert!(head.starts_with("HTTP/1.1 400 Bad Request\r\n"), "{head}");

		// Header > 16 KiB -> 431 Request Header Fields Too Large
		let huge_val = "a".repeat(MAX_HEAD + 512);
		let huge_req = format!("GET {path}?t={token} HTTP/1.1\r\nX-Pad: {huge_val}\r\n\r\n");
		let (head, _) = send_raw(handle.bind_addr, huge_req.as_bytes()).await;
		assert!(head.starts_with("HTTP/1.1 431 Request Header Fields Too Large\r\n"), "{head}");

		let _ = shutdown.send(());
		let _ = task.await;
	}

	#[test]
	fn same_secret_and_resolve_host_validate_inputs() {
		assert!(same_secret(b"abcdef0123456789", b"abcdef0123456789"));
		assert!(!same_secret(b"abcdef0123456789", b"abcdef0123456780"));
		assert!(!same_secret(b"short", b"longer"));

		let zero_err = resolve_host(Some("0.0.0.0")).unwrap_err();
		assert!(zero_err.to_string().contains("0.0.0.0"));
		assert!(!vag_cli_core::report::hints(&zero_err).is_empty());

		let bad_err = resolve_host(Some("not-an-ip")).unwrap_err();
		assert!(bad_err.to_string().contains("not-an-ip"));
		assert!(!vag_cli_core::report::hints(&bad_err).is_empty());

		let loopback = resolve_host(Some("127.0.0.1")).unwrap();
		assert_eq!(loopback, Ipv4Addr::LOCALHOST);
		assert!(loopback.is_loopback());

		let lan = resolve_host(Some("192.168.1.42")).unwrap();
		assert_eq!(lan, Ipv4Addr::new(192, 168, 1, 42));

		let cgnat = resolve_host(Some("100.64.0.10")).unwrap();
		assert_eq!(cgnat, Ipv4Addr::new(100, 64, 0, 10));

		// Public and RFC 2544 TUN addresses must be rejected by --host.
		assert!(resolve_host(Some("8.8.8.8")).is_err());
		assert!(resolve_host(Some("198.18.0.1")).is_err());

		// Usable LAN / shared-space filter must reject public, FakeIP TUN (198.18.0.0/15), & local-only IPs.
		assert!(is_usable_lan_ipv4(Ipv4Addr::new(10, 0, 0, 2)));
		assert!(is_usable_lan_ipv4(Ipv4Addr::new(192, 168, 1, 10)));
		assert!(is_usable_lan_ipv4(Ipv4Addr::new(172, 16, 0, 5)));
		assert!(is_usable_lan_ipv4(Ipv4Addr::new(100, 64, 0, 10)));
		assert!(is_cgnat_ipv4(Ipv4Addr::new(100, 64, 0, 10)));
		assert!(!is_cgnat_ipv4(Ipv4Addr::new(100, 63, 255, 255)));
		assert!(!is_usable_lan_ipv4(Ipv4Addr::new(8, 8, 8, 8)));
		assert!(!is_usable_lan_ipv4(Ipv4Addr::new(198, 18, 0, 1)));
		assert!(!is_usable_lan_ipv4(Ipv4Addr::new(198, 19, 255, 254)));
		assert!(!is_usable_lan_ipv4(Ipv4Addr::LOCALHOST));
		assert!(!is_usable_lan_ipv4(Ipv4Addr::new(169, 254, 1, 1)));
		assert!(!is_usable_lan_ipv4(Ipv4Addr::UNSPECIFIED));
	}

	#[tokio::test]
	async fn invalid_token_lockout_returns_429_after_limit() {
		let bundle = Arc::new(b"test-bundle".to_vec());
		let (handle, task, shutdown) = start("SIMVIN00000000001".to_string(), bundle, "0".repeat(64), Ipv4Addr::LOCALHOST, 0)
			.await
			.unwrap();
		assert_eq!(handle.bind_addr.ip(), IpAddr::V4(Ipv4Addr::LOCALHOST));

		let bad_req = "GET /p/SIMVIN00000000001?t=000000 HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n";
		for _ in 0..MAX_INVALID_TOKEN_ATTEMPTS {
			let (head, _) = send_raw(handle.bind_addr, bad_req.as_bytes()).await;
			assert!(head.starts_with("HTTP/1.1 403 Forbidden\r\n"), "{head}");
		}
		let (locked_head, _) = send_raw(handle.bind_addr, bad_req.as_bytes()).await;
		assert!(locked_head.starts_with("HTTP/1.1 429 Too Many Requests\r\n"), "{locked_head}");

		let _ = shutdown.send(());
		let _ = task.await;
	}
}
