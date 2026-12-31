//! Getting hold of a VCDS installation when the machine has none.
//!
//! `vagcan setup` needs an installation to parse. Somebody who has VCDS points
//! at it; somebody who has not had, until now, nothing to do but read a link.
//! So the archives are hosted, and this fetches one — as a *step of* `setup`,
//! not a command of its own: the download is a means to an installation, and
//! the run continues into the same parse either way.
//!
//! ## What this deliberately does not do
//!
//! It adds no HTTP client and no zip decoder to the dependency tree. `curl` and
//! `unzip` are on every macOS and every ordinary Linux, they are what a person
//! would use by hand, and `curl` draws a better progress bar than anything that
//! would be written here. A missing one is reported by name with the manual
//! commands to run instead, which is a far better failure than ninety megabytes
//! of new dependencies for one download.
//!
//! ## What it checks
//!
//! The archive is around 90 MB and the interesting failure is not "the download
//! failed" but "the download stopped". A truncated zip unpacks into a partial
//! VCDS installation, and the symptom surfaces days later as label files that is
//! quietly missing files. So the length is asked for first and compared against
//! what arrived, the bytes are checked for a zip's own signature, and anything
//! short is deleted rather than unpacked.

use std::path::{Path, PathBuf};

use anyhow::{Context, Result, anyhow};
use vag_cli_core::report::Advice as _;

/// Where the archives are served from.
///
/// One place to edit. They are Git LFS objects in this project's own
/// repository and GitHub serves the real bytes through `raw/` **for a public
/// repository** — so this resolves once the repository is public, and 404s
/// while it is private. That is the precondition, not a bug to work around: no
/// token belongs in a program anybody can run.
pub const ARCHIVE_BASE: &str = "https://github.com/pashokitsme/vagcan/raw/master/vendor";

/// The build this fetches.
///
/// Ross-Tech ship the label text translated, and for a while this offered the
/// Russian build alongside. It no longer does, because the two are not equal:
/// the Russian build's text table masks its key, so it yields fault text and
/// labels but **no measurement names**, and nothing offline recovers them
/// (`ARCHITECTURE.md`, "The file formats"). Offering it as a peer was offering a
/// quietly lesser install. Somebody who has that build can still point `setup`
/// straight at it — and then the tool says which part it cannot give them.
const BUILD: &str = "en";

/// The zip signature, so a truncated or error-page download is caught before it
/// is handed to `unzip` (PKWARE APPNOTE §4.3.7).
const ZIP_MAGIC: &[u8; 4] = b"PK\x03\x04";

/// Where downloaded installations are kept.
///
/// Under `~/.vagcan/vendor`, beside everything else this tool owns, and *not*
/// under `labels/`: that directory holds what was parsed out of an
/// installation, and this is the installation.
pub fn vendor_dir() -> Result<PathBuf> {
	Ok(crate::datadir::vagcan_dir()?.join("vendor"))
}
/// The ODIS platform projects hosted under [`ARCHIVE_BASE`]`/odis/<ID>.zip`.
///
/// Unmodified VW ODIS-Service archives tracked in Git LFS for the core MQB and
/// MQB Evo platforms so `vagcan setup --download <ID>` works without extracting
/// an ISO by hand.
pub const HOSTED_ODIS: &[(&str, &str)] = &[
	("SK37X", "Skoda Octavia III, Karoq, Kodiaq (MQB)"),
	("SK38X", "Skoda Octavia IV (MQB Evo)"),
	("SK38XPA", "Skoda Octavia IV FL, Kodiaq II (MQB Evo PA)"),
	("VW37X", "VW Golf VII, Tiguan II, Touran II, Taos, Jetta VII"),
	("VW38X", "VW Golf VIII (MQB Evo)"),
	("VW38XPA", "VW Golf VIII FL, Tiguan III, Tayron (MQB Evo PA)"),
	("AU37X", "Audi A3 8V, Q2, Q3 F3, TT 8S (MQB)"),
	("AU38X", "Audi A3 8Y (MQB Evo)"),
	("AU38XPA", "Audi A3 8Y FL, Q3 NF (MQB Evo PA)"),
];

/// Normalise a requested hosted ODIS project id, refusing unknown names when
/// using the default repository host. A custom `VAGCAN_ARCHIVE_BASE` may host
/// additional platform projects (for example on a local file server), so any
/// valid project folder name is accepted there.
pub fn hosted_odis(base: &str, id: &str) -> Result<String> {
	let wanted = id.trim();
	if let Some((known, _)) = HOSTED_ODIS.iter().find(|(known, _)| known.eq_ignore_ascii_case(wanted)) {
		return Ok((*known).to_string());
	}
	if base != ARCHIVE_BASE {
		let upper = wanted.to_ascii_uppercase();
		return crate::project::folder_name(&upper);
	}
	let list = HOSTED_ODIS.iter().map(|(k, _)| *k).collect::<Vec<_>>().join(", ");
	Err(
		anyhow!("unknown hosted ODIS project `{wanted}`")
			.help(format!("available projects: {list}"))
			.help("or pass a local ODIS project folder or `.zip` archive to `vagcan setup <path>`"),
	)
}

/// Base URL for `vagcan setup --download`: `VAGCAN_ARCHIVE_BASE` when set, else [`ARCHIVE_BASE`].
pub fn archive_base() -> String {
	std::env::var("VAGCAN_ARCHIVE_BASE")
		.ok()
		.map(|v| v.trim().trim_end_matches('/').to_string())
		.filter(|v| !v.is_empty())
		.unwrap_or_else(|| ARCHIVE_BASE.to_string())
}

/// Fetch one hosted ODIS project `.zip` archive and return its local path under
/// `~/.vagcan/vendor/odis/<ID>.zip`.
///
/// Reuses an archive already present and valid on disk without re-downloading.
/// `setup` removes the downloaded `.zip` once it has been indexed into
/// `cache.sqlite` so the archive does not sit alongside the SQLite cache.
pub fn fetch_odis(base: &str, project_id: &str) -> Result<PathBuf> {
	let id = hosted_odis(base, project_id)?;
	let dir = vendor_dir()?.join("odis");
	let archive = dir.join(format!("{id}.zip"));
	if vag_data_labels::odis::is_archive(&archive) {
		vag_cli_core::note!("odis  using the archive already at {}", archive.display());
		return Ok(archive);
	}
	std::fs::create_dir_all(&dir).with_context(|| format!("creating {}", dir.display()))?;
	let url = format!("{base}/odis/{id}.zip");
	download_odis(&url, &archive, &id)?;
	Ok(archive)
}

/// Remove a downloaded ODIS archive once `setup` has indexed it, and prune empty
/// `vendor/odis` and `vendor` directories. Never touches paths outside `vendor/odis/`.
pub fn cleanup_downloaded_odis(archive: &Path) {
	if !is_downloaded_odis_path(archive) {
		return;
	}
	let _ = std::fs::remove_file(archive);
	prune_empty_vendor_dirs();
}

/// `~/.vagcan/vendor`, with the existing `~/.vagcan` root canonicalized so paths
/// recorded before `vendor/` was pruned still match when `HOME` traverses a symlink.
fn canonical_vendor_dir() -> Option<PathBuf> {
	let root = crate::datadir::vagcan_dir().ok()?;
	let base = std::fs::canonicalize(&root).unwrap_or(root);
	Some(base.join("vendor"))
}

/// Whether `path` points to a hosted ODIS archive path managed under `~/.vagcan/vendor/odis/`.
pub fn is_downloaded_odis_path(path: &Path) -> bool {
	let Ok(vendor) = vendor_dir() else {
		return false;
	};
	let raw_odis = vendor.join("odis");
	if path.starts_with(&raw_odis) {
		return true;
	}
	let Some(canon_odis) = canonical_vendor_dir().map(|v| v.join("odis")) else {
		return false;
	};
	let norm_path = PathBuf::from(vag_data_db::normalise_dir(&path.display().to_string()));
	path.starts_with(&canon_odis) || norm_path.starts_with(&canon_odis)
}

/// Remove managed vendor files belonging to a dropped source (downloaded VCDS unpacked tree
/// or leftover downloaded ODIS `.zip`). Never touches user-supplied paths outside `~/.vagcan/vendor/`.
pub fn remove_downloaded(kind: &str, source_path: &Path) -> Option<String> {
	let vendor = vendor_dir().ok()?;
	let canon_vendor = canonical_vendor_dir().unwrap_or_else(|| vendor.clone());
	let norm_source = PathBuf::from(vag_data_db::normalise_dir(&source_path.display().to_string()));
	if !source_path.starts_with(&vendor) && !source_path.starts_with(&canon_vendor) && !norm_source.starts_with(&canon_vendor) {
		return None;
	}
	match kind {
		vag_data_db::ODIS => {
			if source_path.is_file() && std::fs::remove_file(source_path).is_ok() {
				prune_empty_vendor_dirs();
				return source_path.file_name().map(|n| n.to_string_lossy().into_owned());
			}
			None
		}
		vag_data_db::VCDS => {
			let unpacked = vendor.join(format!("vcds-{BUILD}"));
			let archive = vendor.join(format!("vcds-{BUILD}.zip"));
			let mut removed = false;
			if unpacked.is_dir() && std::fs::remove_dir_all(&unpacked).is_ok() {
				removed = true;
			}
			if archive.is_file() && std::fs::remove_file(&archive).is_ok() {
				removed = true;
			}
			if removed {
				prune_empty_vendor_dirs();
				return Some(format!("vendor/vcds-{BUILD}"));
			}
			None
		}
		_ => None,
	}
}

/// Remove `~/.vagcan/vendor/odis` and `~/.vagcan/vendor` when empty.
fn prune_empty_vendor_dirs() {
	let Ok(vendor) = vendor_dir() else {
		return;
	};
	let _ = std::fs::remove_dir(vendor.join("odis"));
	let _ = std::fs::remove_dir(vendor);
}

/// Download one ODIS `.zip` archive to `into`, checking its length, signature,
/// and central directory before moving it into place.
fn download_odis(url: &str, into: &Path, id: &str) -> Result<()> {
	need_tool("curl", url)?;
	let expected = content_length(url);
	let part = into.with_extension("zip.part");
	let _ = std::fs::remove_file(&part);

	vag_cli_core::say!("downloading {url}");
	let status = std::process::Command::new("curl")
		.args(["--fail", "--location", "--progress-bar", "--output"])
		.arg(&part)
		.arg(url)
		.status()
		.with_context(|| format!("running curl for {url}"))?;
	if !status.success() {
		let _ = std::fs::remove_file(&part);
		return Err(
			anyhow!("downloading ODIS project {id} from {url} failed ({status})")
				.help("check your network connection or pass a local ODIS folder / `.zip` to `vagcan setup <path>`"),
		);
	}
	check_archive(&part, expected)?;
	if !vag_data_labels::odis::is_archive(&part) {
		let _ = std::fs::remove_file(&part);
		return Err(
			anyhow!("downloaded {id}.zip is not a valid ODIS project archive")
				.note("nothing was kept")
				.help("run `vagcan setup` again or pass a local ODIS folder / `.zip`"),
		);
	}
	std::fs::rename(&part, into).with_context(|| format!("moving the download into {}", into.display()))?;
	Ok(())
}

/// Fetch and unpack an installation, and return the directory it landed in.
///
/// An installation already unpacked is used as it stands: the archive does not
/// change, and re-downloading ninety megabytes because a later step failed
/// would be its own reason not to run this again.
pub fn fetch(base: &str) -> Result<PathBuf> {
	let dir = vendor_dir()?;
	let unpacked = dir.join(format!("vcds-{BUILD}"));
	if unpacked.is_dir() && std::fs::read_dir(&unpacked).is_ok_and(|d| d.count() > 0) {
		let root = install_root(&unpacked);
		vag_cli_core::note!("vcds  using the installation already at {}", root.display());
		return Ok(root);
	}
	std::fs::create_dir_all(&dir).with_context(|| format!("creating {}", dir.display()))?;

	let url = format!("{base}/vcds-{BUILD}.zip");
	let archive = dir.join(format!("vcds-{BUILD}.zip"));
	download(&url, &archive)?;
	unpack(&archive, &unpacked)?;
	// Once unpacked, the ~86 MB archive is redundant; future runs reuse `unpacked`.
	let _ = std::fs::remove_file(&archive);
	Ok(install_root(&unpacked))
}

/// The installation root inside what an archive unpacked into.
///
/// An archive made by zipping a folder holds that folder, so its labels land one
/// level down (`vcds-en/vcds-en/Labels`). When the unpacked directory is not an
/// installation itself and holds exactly one directory and nothing else, that
/// directory is the root. Anything else is left where it is, and the label search
/// that follows says what is missing.
fn install_root(unpacked: &Path) -> PathBuf {
	let is_install = |dir: &Path| dir.join("Labels").is_dir() || dir.join(crate::registry::ODX_DIR).is_dir();
	if is_install(unpacked) {
		return unpacked.to_path_buf();
	}
	let entries: Vec<_> = match std::fs::read_dir(unpacked) {
		Ok(dir) => dir.flatten().filter(|e| !e.file_name().to_string_lossy().starts_with('.')).collect(),
		Err(_) => return unpacked.to_path_buf(),
	};
	match entries.as_slice() {
		[only] if only.path().is_dir() => only.path(),
		_ => unpacked.to_path_buf(),
	}
}

/// Download `url` to `into`, with a progress bar, checking what arrived.
fn download(url: &str, into: &Path) -> Result<()> {
	need_tool("curl", url)?;
	let expected = content_length(url);
	// Into a part file: a `vcds-en.zip` left behind by an interrupted run is
	// indistinguishable from a complete one at a glance, and the next run would
	// unpack it.
	let part = into.with_extension("zip.part");
	let _ = std::fs::remove_file(&part);

	// The one line a download of minutes gets; curl draws its own bar on stderr.
	vag_cli_core::say!("downloading {url}");
	let status = std::process::Command::new("curl")
		// `--fail` so an HTML error page is not saved as a zip; `--location`
		// because the hosting redirects to object storage.
		.args(["--fail", "--location", "--progress-bar", "--output"])
		.arg(&part)
		.arg(url)
		.status()
		.with_context(|| format!("running curl for {url}"))?;
	if !status.success() {
		let _ = std::fs::remove_file(&part);
		return Err(fetch_by_hand(anyhow!("downloading {url} failed ({status})")));
	}
	check_archive(&part, expected)?;
	std::fs::rename(&part, into).with_context(|| format!("moving the download into {}", into.display()))?;
	Ok(())
}

/// What the server says the archive is, when it will say.
///
/// Best effort. A server that declines to state a length is not a reason to
/// refuse the download — it is a reason to fall back to the signature and size
/// checks, which catch the same failure less precisely.
fn content_length(url: &str) -> Option<u64> {
	let out = std::process::Command::new("curl")
		.args(["--silent", "--location", "--head", url])
		.output()
		.ok()?;
	String::from_utf8_lossy(&out.stdout)
		.lines()
		.filter_map(|line| line.split_once(':'))
		.filter(|(name, _)| name.eq_ignore_ascii_case("content-length"))
		.filter_map(|(_, value)| value.trim().parse::<u64>().ok())
		.next_back()
}

/// Whether what arrived is a whole archive.
///
/// The failure being guarded is not "it did not download" — that is loud — but
/// "it stopped". A truncated zip unpacks into a VCDS installation missing an
/// arbitrary tail of its label files, and nothing downstream can tell that from
/// label files that genuinely lacks them.
pub fn check_archive(path: &Path, expected: Option<u64>) -> Result<()> {
	let got = std::fs::metadata(path)
		.with_context(|| format!("the download {} is not there", path.display()))?
		.len();
	if let Some(want) = expected {
		if got != want {
			let _ = std::fs::remove_file(path);
			// Nothing unpacked: a partial archive becomes an installation missing
			// files, and that surfaces days later as label files with holes in them.
			return Err(
				anyhow!("the download stopped at {got} bytes of {want}")
					.note("nothing was unpacked")
					.help("run `vagcan setup` again"),
			);
		}
	}
	let mut magic = [0u8; 4];
	let read = {
		use std::io::Read;
		std::fs::File::open(path)
			.with_context(|| format!("reading {}", path.display()))?
			.read(&mut magic)
			.unwrap_or(0)
	};
	if read < 4 || &magic != ZIP_MAGIC {
		let _ = std::fs::remove_file(path);
		return Err(fetch_by_hand(anyhow!("what arrived is not a zip archive").note("nothing was unpacked")));
	}
	Ok(())
}

/// A download that failed, and the way round it: fetch an installation by hand and read it.
fn fetch_by_hand(err: anyhow::Error) -> anyhow::Error {
	err
		.help(format!("fetch an installation yourself from {}", crate::missing::VCDS_DOWNLOAD))
		.help("then run `vagcan setup /path/to/VCDS`")
}

/// Unpack the archive into `into`.
fn unpack(archive: &Path, into: &Path) -> Result<()> {
	need_tool("unzip", "")?;
	vag_cli_core::note!("vcds  unpacking into {}", into.display());
	std::fs::create_dir_all(into).with_context(|| format!("creating {}", into.display()))?;
	let status = std::process::Command::new("unzip")
		.args(["-q", "-o"])
		.arg(archive)
		.arg("-d")
		.arg(into)
		.status()
		.context("running unzip")?;
	if !status.success() {
		return Err(anyhow!("unpacking {} failed ({status})", archive.display()).help("delete it and run `vagcan setup` again"));
	}
	Ok(())
}

/// Refuse early, by name, when a tool this needs is not installed.
fn need_tool(tool: &str, url: &str) -> Result<()> {
	if std::process::Command::new(tool)
		.arg("--version")
		.stdout(std::process::Stdio::null())
		.stderr(std::process::Stdio::null())
		.status()
		.is_ok()
	{
		return Ok(());
	}
	// The download is `curl` and `unzip` rather than a dependency of this program,
	// so a missing one is done by hand.
	let url = if url.is_empty() {
		ARCHIVE_BASE.to_string() + "/vcds-" + BUILD + ".zip"
	} else {
		url.to_string()
	};
	Err(anyhow!("`{tool}` is not installed").help(format!(
		"install it, or by hand: `curl -L -o vcds.zip {url} && unzip vcds.zip -d vcds && vagcan setup vcds`"
	)))
}

#[cfg(test)]
mod tests {
	use super::*;

	fn temp(tag: &str) -> PathBuf {
		let dir = std::env::temp_dir().join(format!("vagcan-vendor-{tag}-{}-{:?}", std::process::id(), std::thread::current().id()));
		let _ = std::fs::remove_dir_all(&dir);
		std::fs::create_dir_all(&dir).unwrap();
		dir
	}

	#[test]
	fn a_download_that_stopped_short_is_deleted_rather_than_unpacked() {
		// The failure this guard exists for. Ninety megabytes over a phone
		// tether ends early often enough, and a partial zip becomes a VCDS
		// installation with an arbitrary tail of its label files missing —
		// which reads, days later, as label files that never had them.
		let dir = temp("short");
		let file = dir.join("vcds-en.zip");
		std::fs::write(&file, b"PK\x03\x04partial").unwrap();
		let err = vag_cli_core::report::render(
			&check_archive(&file, Some(90_000_000)).unwrap_err(),
			0,
			vag_cli_core::report::Colour::Never,
		);
		assert!(err.contains("the download stopped"), "{err}");
		assert!(err.contains("nothing was unpacked"), "{err}");
		assert!(!file.exists(), "a short download must not be left to be found later");
		let _ = std::fs::remove_dir_all(&dir);
	}

	#[test]
	fn something_that_is_not_an_archive_is_never_handed_to_unzip() {
		// An HTML error page is a 200 with a length, and it is exactly what a
		// private repository serves in place of the object.
		let dir = temp("html");
		let file = dir.join("vcds-en.zip");
		std::fs::write(&file, b"<!DOCTYPE html><title>404</title>").unwrap();
		let err = check_archive(&file, None).unwrap_err().to_string();
		assert!(err.contains("not a zip archive"), "{err}");
		assert!(!file.exists());
		let _ = std::fs::remove_dir_all(&dir);
	}

	#[test]
	fn a_whole_archive_passes_both_checks() {
		let dir = temp("whole");
		let file = dir.join("vcds-en.zip");
		let bytes = b"PK\x03\x04\x00\x00\x00\x00";
		std::fs::write(&file, bytes).unwrap();
		assert!(check_archive(&file, Some(bytes.len() as u64)).is_ok());
		assert!(file.exists());
		let _ = std::fs::remove_dir_all(&dir);
	}

	#[test]
	fn an_archive_with_one_top_folder_is_rooted_at_that_folder() {
		// The hosted zip holds `vcds-en/Labels/…`, so unpacking it into
		// `vendor/vcds-en` put the labels one level down and setup said "no label
		// files under …/vcds-en" (2026-10-21).
		let dir = temp("nested");
		let inner = dir.join("vcds-en");
		std::fs::create_dir_all(inner.join("Labels")).unwrap();
		assert_eq!(install_root(&dir), inner);
		let _ = std::fs::remove_dir_all(&dir);
	}

	#[test]
	fn an_archive_unpacked_flat_is_rooted_where_it_was_unpacked() {
		let dir = temp("flat");
		std::fs::create_dir_all(dir.join("Labels")).unwrap();
		std::fs::create_dir_all(dir.join("UDS_EV")).unwrap();
		assert_eq!(install_root(&dir), dir);
		// One folder that is not an installation's own is not descended into either:
		// the root stays where it was, and the label search says what is missing.
		let other = temp("other");
		std::fs::create_dir_all(other.join("something")).unwrap();
		std::fs::write(other.join("readme.txt"), b"x").unwrap();
		assert_eq!(install_root(&other), other);
		let _ = std::fs::remove_dir_all(&dir);
		let _ = std::fs::remove_dir_all(&other);
	}

	#[test]
	fn the_url_is_one_edit_and_names_the_language() {
		// The archives may be hosted elsewhere later, and a URL assembled at
		// three call sites is how that becomes a hunt.
		assert!(ARCHIVE_BASE.starts_with("https://"), "{ARCHIVE_BASE}");
		assert!(!ARCHIVE_BASE.ends_with('/'), "the language is joined with a slash");
	}

	#[test]
	fn hosted_odis_matches_case_insensitively_and_refuses_unknown() {
		assert_eq!(hosted_odis(ARCHIVE_BASE, "sk37x").unwrap(), "SK37X");
		assert_eq!(hosted_odis(ARCHIVE_BASE, " VW38XPA ").unwrap(), "VW38XPA");
		assert_eq!(hosted_odis(ARCHIVE_BASE, "au38x").unwrap(), "AU38X");
		assert_eq!(hosted_odis("https://files.home", "au49x").unwrap(), "AU49X");
		let err = vag_cli_core::report::render(&hosted_odis(ARCHIVE_BASE, "NOPE99").unwrap_err(), 0, vag_cli_core::report::Colour::Never);
		assert!(err.contains("unknown hosted ODIS project"), "{err}");
		assert!(err.contains("SK37X") && err.contains("AU38XPA"), "{err}");
	}
}
