//! Opening an ODIS-Service project directly from its `.zip` archive.
//!
//! ODIS distributions ship each platform project as a `.zip` holding one directory
//! (`SK37X/AStringData.data.gz`, `SK37X/0.0.0@….key`/`.db`, `SK37X/index.xml`, …).
//! This module inspects an archive's central directory without unpacking it
//! ([`is_archive`]) and extracts it into a temporary directory that cleans itself
//! up on [`Drop`] ([`unpack`]).
//!
//! Written directly against PKWARE APPNOTE §4.3 using `miniz_oxide` (already a
//! dependency for `.db`/`.gz` pools) so `vag-data-labels` adds no new crates and
//! needs no external `unzip` binary.

use std::collections::BTreeSet;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

use rayon::prelude::*;

use super::Error;

/// PKWARE APPNOTE §4.3 signatures.
const LOCAL_HEADER_SIG: u32 = 0x0403_4b50;
const CENTRAL_HEADER_SIG: u32 = 0x0201_4b50;
const EOCD_SIG: u32 = 0x0605_4b50;

/// Compression methods used by ODIS archives.
const METHOD_STORED: u16 = 0;
const METHOD_DEFLATE: u16 = 8;

/// Maximum End-of-Central-Directory record size: 22-byte fixed body + 65535-byte comment.
const MAX_EOCD_WINDOW: u64 = 22 + 0xFFFF;

/// ODIS string pool names recognised inside an archive, matching `strings::Strings::open`.
const ODIS_STRINGS: [&str; 2] = ["AStringData.data.gz", "AStringData.data"];

/// Counter keeping concurrent temporary extraction directories unique within one process.
static NEXT_TEMP_ID: AtomicU64 = AtomicU64::new(0);

/// A temporary directory holding an unpacked archive, removed when dropped.
#[derive(Debug)]
pub(super) struct TempDir {
	path: PathBuf,
}

impl TempDir {
	/// Create a fresh directory under the system temp directory.
	fn create() -> Result<Self, Error> {
		let base = std::env::temp_dir();
		let pid = std::process::id();
		for _ in 0..1024 {
			let seq = NEXT_TEMP_ID.fetch_add(1, Ordering::Relaxed);
			let path = base.join(format!("vagcan-odis-{pid}-{seq}"));
			match std::fs::create_dir(&path) {
				Ok(()) => return Ok(Self { path }),
				Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => continue,
				Err(e) => return Err(Error::Io(e)),
			}
		}
		Err(Error::Io(std::io::Error::new(
			std::io::ErrorKind::AlreadyExists,
			"could not allocate a temporary directory for ODIS archive extraction",
		)))
	}

	pub(super) fn path(&self) -> &Path {
		&self.path
	}
}

impl Drop for TempDir {
	fn drop(&mut self) {
		let _ = std::fs::remove_dir_all(&self.path);
	}
}

/// One entry read from the ZIP Central Directory.
struct Entry {
	name: String,
	method: u16,
	crc32: u32,
	comp_size: u32,
	uncomp_size: u32,
	local_header_offset: u32,
}

/// Whether `path` is a `.zip` file containing an ODIS-Service project
/// (`AStringData.data[.gz]` and at least one `.key` pool, either at the archive
/// root or inside a single top-level directory).
///
/// Reads only the ZIP Central Directory — never decompresses any entry.
pub fn is_archive(path: &Path) -> bool {
	if !path.is_file() {
		return false;
	}
	let Ok(entries) = read_central_directory_from_file(path) else {
		return false;
	};
	has_odis_layout(&entries)
}

/// Unpack an ODIS `.zip` archive into a temporary directory and return `(guard, project_root)`.
///
/// `project_root` is the single top-level directory inside the archive when the
/// project sits one level down (the layout every VW ODIS `.zip` uses), or the
/// temporary directory itself for a flat archive. Dropping `guard` deletes the
/// temporary directory.
pub(super) fn unpack(path: &Path) -> Result<(TempDir, PathBuf), Error> {
	let data = std::fs::read(path)?;
	let entries = parse_central_directory(&data)?;
	if !has_odis_layout(&entries) {
		return Err(Error::Missing(format!(
			"{} is a zip archive, not an ODIS project (expected AStringData.data.gz and <pool>.key)",
			path.display()
		)));
	}

	let temp = TempDir::create()?;

	// Collect validated file entries and create all parent directories up front so
	// parallel workers only write distinct files.
	let mut files: Vec<(&Entry, PathBuf)> = Vec::with_capacity(entries.len());
	let mut dirs: BTreeSet<PathBuf> = BTreeSet::new();
	for entry in &entries {
		if entry.name.ends_with('/') {
			continue;
		}
		let rel = safe_relative_path(&entry.name)?;
		if is_ignorable_entry(&rel) {
			continue;
		}
		let dest = temp.path().join(&rel);
		if let Some(parent) = dest.parent()
			&& parent != temp.path()
		{
			dirs.insert(parent.to_path_buf());
		}
		files.push((entry, dest));
	}
	for dir in dirs {
		std::fs::create_dir_all(&dir)?;
	}

	files.par_iter().try_for_each(|(entry, dest)| {
		let payload = extract_entry(&data, entry)?;
		std::fs::write(dest, &payload)?;
		Ok::<(), Error>(())
	})?;

	let root = project_root(temp.path());
	Ok((temp, root))
}

/// Whether the archive entries hold an ODIS string pool and at least one `.key`
/// pool directly at the archive root or under a single top-level directory.
fn has_odis_layout(entries: &[Entry]) -> bool {
	let mut root_files: Vec<&str> = Vec::new();
	let mut top_dirs: BTreeSet<&str> = BTreeSet::new();
	let mut nested_files: Vec<(&str, &str)> = Vec::new();

	for entry in entries {
		let trimmed = entry.name.trim_end_matches('/');
		if trimmed.is_empty() {
			continue;
		}
		let mut parts = trimmed.split('/');
		let Some(first) = parts.next() else { continue };
		if is_ignorable_name(first) {
			continue;
		}
		if entry.name.ends_with('/') {
			top_dirs.insert(first);
			continue;
		}
		match (parts.next(), parts.next()) {
			(None, _) => root_files.push(first),
			(Some(second), None) => {
				top_dirs.insert(first);
				nested_files.push((first, second));
			}
			(Some(_), Some(_)) => {
				top_dirs.insert(first);
			}
		}
	}

	let names: Vec<&str> = if !root_files.is_empty() {
		root_files
	} else if top_dirs.len() == 1 {
		let only = *top_dirs.iter().next().expect("checked len == 1");
		nested_files.into_iter().filter(|(dir, _)| *dir == only).map(|(_, file)| file).collect()
	} else {
		return false;
	};

	let has_strings = names.iter().any(|name| ODIS_STRINGS.contains(name));
	let has_pool = names.iter().any(|name| name.ends_with(".key"));
	has_strings && has_pool
}

/// Locate the extracted project directory inside `unpacked`: either `unpacked`
/// itself (flat archive) or its sole non-hidden subdirectory.
fn project_root(unpacked: &Path) -> PathBuf {
	if ODIS_STRINGS.iter().any(|name| unpacked.join(name).is_file()) {
		return unpacked.to_path_buf();
	}
	let Ok(listing) = std::fs::read_dir(unpacked) else {
		return unpacked.to_path_buf();
	};
	let children: Vec<PathBuf> = listing
		.flatten()
		.map(|e| e.path())
		.filter(|p| p.file_name().and_then(|n| n.to_str()).is_some_and(|n| !is_ignorable_name(n)))
		.collect();
	match children.as_slice() {
		[only] if only.is_dir() => only.clone(),
		_ => unpacked.to_path_buf(),
	}
}

/// Skip macOS resource-fork metadata and dotfiles when classifying or unpacking.
fn is_ignorable_name(name: &str) -> bool {
	name == "__MACOSX" || name.starts_with('.')
}

fn is_ignorable_entry(rel: &Path) -> bool {
	rel.components().next().is_some_and(|c| match c {
		Component::Normal(s) => s.to_str().is_some_and(is_ignorable_name),
		_ => false,
	})
}

/// Validate that a ZIP entry name stays strictly inside the target directory.
fn safe_relative_path(name: &str) -> Result<PathBuf, Error> {
	if name.contains('\\') || name.contains('\0') {
		return Err(Error::Format(format!("unsafe zip entry path: {name:?}")));
	}
	let mut out = PathBuf::new();
	for part in name.split('/') {
		if part.is_empty() {
			continue;
		}
		if part == "." || part == ".." {
			return Err(Error::Format(format!("zip entry escapes extraction directory: {name:?}")));
		}
		let path = Path::new(part);
		let mut comps = path.components();
		match (comps.next(), comps.next()) {
			(Some(Component::Normal(s)), None) => out.push(s),
			_ => return Err(Error::Format(format!("unsafe zip entry path: {name:?}"))),
		}
	}
	if out.as_os_str().is_empty() {
		return Err(Error::Format(format!("empty zip entry path: {name:?}")));
	}
	Ok(out)
}

/// Read only the EOCD and Central Directory from a ZIP file on disk.
fn read_central_directory_from_file(path: &Path) -> Result<Vec<Entry>, Error> {
	let mut file = File::open(path)?;
	let len = file.metadata()?.len();
	if len < 22 {
		return Err(Error::Format("file is too small to be a zip archive".into()));
	}
	let window_len = len.min(MAX_EOCD_WINDOW) as usize;
	file.seek(SeekFrom::Start(len - window_len as u64))?;
	let mut tail = vec![0u8; window_len];
	file.read_exact(&mut tail)?;

	let (cd_offset, cd_size, entry_count) = find_eocd(&tail, len)?;
	file.seek(SeekFrom::Start(cd_offset))?;
	let mut cd = vec![0u8; cd_size as usize];
	file.read_exact(&mut cd)?;
	parse_cd_entries(&cd, entry_count)
}

/// Parse the EOCD and Central Directory from an in-memory ZIP buffer.
fn parse_central_directory(data: &[u8]) -> Result<Vec<Entry>, Error> {
	let len = data.len() as u64;
	if len < 22 {
		return Err(Error::Format("file is too small to be a zip archive".into()));
	}
	let window_len = len.min(MAX_EOCD_WINDOW) as usize;
	let tail = &data[data.len() - window_len..];
	let (cd_offset, cd_size, entry_count) = find_eocd(tail, len)?;
	let start = cd_offset as usize;
	let end = start
		.checked_add(cd_size as usize)
		.ok_or_else(|| Error::Format("zip central directory overflows".into()))?;
	let cd = data
		.get(start..end)
		.ok_or_else(|| Error::Format("zip central directory extends past end of file".into()))?;
	parse_cd_entries(cd, entry_count)
}

/// Locate the End-of-Central-Directory record in `tail`, returning `(cd_offset, cd_size, entry_count)`.
fn find_eocd(tail: &[u8], file_len: u64) -> Result<(u64, u64, usize), Error> {
	let mut pos = tail.len().saturating_sub(22);
	loop {
		if read_u32(tail, pos)? == EOCD_SIG {
			let comment_len = read_u16(tail, pos + 20)? as usize;
			if pos + 22 + comment_len == tail.len() {
				let disk_num = read_u16(tail, pos + 4)?;
				let cd_disk = read_u16(tail, pos + 6)?;
				let entries_on_disk = read_u16(tail, pos + 8)?;
				let total_entries = read_u16(tail, pos + 10)?;
				let cd_size = read_u32(tail, pos + 12)?;
				let cd_offset = read_u32(tail, pos + 16)?;
				if disk_num != 0 || cd_disk != 0 || entries_on_disk != total_entries {
					return Err(Error::Format("multi-disk zip archives are not supported".into()));
				}
				if total_entries == 0xFFFF || cd_size == 0xFFFF_FFFF || cd_offset == 0xFFFF_FFFF {
					return Err(Error::Format("ZIP64 archives are not supported".into()));
				}
				let end = u64::from(cd_offset)
					.checked_add(u64::from(cd_size))
					.ok_or_else(|| Error::Format("zip central directory overflows".into()))?;
				if end > file_len {
					return Err(Error::Format("zip central directory extends past end of file".into()));
				}
				return Ok((u64::from(cd_offset), u64::from(cd_size), usize::from(total_entries)));
			}
		}
		if pos == 0 {
			break;
		}
		pos -= 1;
	}
	Err(Error::Format("zip end-of-central-directory record not found".into()))
}

/// Parse all Central Directory file headers from `cd`.
fn parse_cd_entries(cd: &[u8], expected: usize) -> Result<Vec<Entry>, Error> {
	let mut entries = Vec::with_capacity(expected);
	let mut at = 0usize;
	for _ in 0..expected {
		if at + 46 > cd.len() {
			return Err(Error::Format("truncated zip central directory".into()));
		}
		if read_u32(cd, at)? != CENTRAL_HEADER_SIG {
			return Err(Error::Format(format!("bad zip central directory signature at offset {at}")));
		}
		let method = read_u16(cd, at + 10)?;
		let crc32 = read_u32(cd, at + 16)?;
		let comp_size = read_u32(cd, at + 20)?;
		let uncomp_size = read_u32(cd, at + 24)?;
		let name_len = read_u16(cd, at + 28)? as usize;
		let extra_len = read_u16(cd, at + 30)? as usize;
		let comment_len = read_u16(cd, at + 32)? as usize;
		let local_header_offset = read_u32(cd, at + 42)?;
		let name_start = at + 46;
		let name_end = name_start + name_len;
		let next = name_end + extra_len + comment_len;
		if next > cd.len() {
			return Err(Error::Format("truncated zip central directory entry".into()));
		}
		let name = std::str::from_utf8(&cd[name_start..name_end])
			.map_err(|_| Error::Format("zip entry name is not valid UTF-8".into()))?
			.to_owned();
		entries.push(Entry {
			name,
			method,
			crc32,
			comp_size,
			uncomp_size,
			local_header_offset,
		});
		at = next;
	}
	Ok(entries)
}

/// Decompress and verify one entry's bytes from the archive buffer.
fn extract_entry(data: &[u8], entry: &Entry) -> Result<Vec<u8>, Error> {
	let off = entry.local_header_offset as usize;
	if off + 30 > data.len() {
		return Err(Error::Format(format!("truncated local header for {}", entry.name)));
	}
	if read_u32(data, off)? != LOCAL_HEADER_SIG {
		return Err(Error::Format(format!("bad local header signature for {}", entry.name)));
	}
	let name_len = read_u16(data, off + 26)? as usize;
	let extra_len = read_u16(data, off + 28)? as usize;
	let start = off + 30 + name_len + extra_len;
	let end = start
		.checked_add(entry.comp_size as usize)
		.ok_or_else(|| Error::Format(format!("compressed size overflow for {}", entry.name)))?;
	let compressed = data
		.get(start..end)
		.ok_or_else(|| Error::Format(format!("truncated data for {}", entry.name)))?;

	let out = match entry.method {
		METHOD_STORED => {
			if entry.comp_size != entry.uncomp_size {
				return Err(Error::Format(format!("stored entry {} size mismatch", entry.name)));
			}
			compressed.to_vec()
		}
		METHOD_DEFLATE => miniz_oxide::inflate::decompress_to_vec_with_limit(compressed, entry.uncomp_size as usize)
			.map_err(|e| Error::Format(format!("deflate failed for {}: {e}", entry.name)))?,
		other => {
			return Err(Error::Format(format!("unsupported zip compression method {other} for {}", entry.name)));
		}
	};

	if out.len() != entry.uncomp_size as usize {
		return Err(Error::Format(format!(
			"uncompressed size mismatch for {}: got {}, expected {}",
			entry.name,
			out.len(),
			entry.uncomp_size
		)));
	}
	let got_crc = crc32_ieee(&out);
	if got_crc != entry.crc32 {
		return Err(Error::Format(format!(
			"CRC-32 mismatch for {}: got {got_crc:#010x}, expected {:#010x}",
			entry.name, entry.crc32
		)));
	}
	Ok(out)
}

fn read_u16(buf: &[u8], offset: usize) -> Result<u16, Error> {
	let bytes: [u8; 2] = buf
		.get(offset..offset + 2)
		.ok_or_else(|| Error::Format("unexpected end of zip metadata".into()))?
		.try_into()
		.unwrap();
	Ok(u16::from_le_bytes(bytes))
}

fn read_u32(buf: &[u8], offset: usize) -> Result<u32, Error> {
	let bytes: [u8; 4] = buf
		.get(offset..offset + 4)
		.ok_or_else(|| Error::Format("unexpected end of zip metadata".into()))?
		.try_into()
		.unwrap();
	Ok(u32::from_le_bytes(bytes))
}

/// Standard IEEE 802.3 CRC-32 (PKWARE APPNOTE §4.4.7).
fn crc32_ieee(bytes: &[u8]) -> u32 {
	let mut crc = 0xFFFF_FFFFu32;
	for &b in bytes {
		crc ^= u32::from(b);
		for _ in 0..8 {
			let mask = (crc & 1).wrapping_neg();
			crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
		}
	}
	!crc
}

#[cfg(test)]
pub(crate) fn write_test_zip(path: &Path, entries: &[(&str, &[u8], bool)]) {
	let mut out = Vec::new();
	let mut cd = Vec::new();
	for &(name, body, deflate) in entries {
		let offset = out.len() as u32;
		let crc = crc32_ieee(body);
		let (method, payload) = if deflate {
			(METHOD_DEFLATE, miniz_oxide::deflate::compress_to_vec(body, 6))
		} else {
			(METHOD_STORED, body.to_vec())
		};
		let comp_len = payload.len() as u32;
		let uncomp_len = body.len() as u32;
		let name_bytes = name.as_bytes();
		let name_len = name_bytes.len() as u16;

		// Local file header
		out.extend_from_slice(&LOCAL_HEADER_SIG.to_le_bytes());
		out.extend_from_slice(&20u16.to_le_bytes()); // version needed
		out.extend_from_slice(&0u16.to_le_bytes()); // flags
		out.extend_from_slice(&method.to_le_bytes());
		out.extend_from_slice(&0u16.to_le_bytes()); // mod time
		out.extend_from_slice(&0u16.to_le_bytes()); // mod date
		out.extend_from_slice(&crc.to_le_bytes());
		out.extend_from_slice(&comp_len.to_le_bytes());
		out.extend_from_slice(&uncomp_len.to_le_bytes());
		out.extend_from_slice(&name_len.to_le_bytes());
		out.extend_from_slice(&0u16.to_le_bytes()); // extra len
		out.extend_from_slice(name_bytes);
		out.extend_from_slice(&payload);

		// Central directory header
		cd.extend_from_slice(&CENTRAL_HEADER_SIG.to_le_bytes());
		cd.extend_from_slice(&20u16.to_le_bytes()); // version made by
		cd.extend_from_slice(&20u16.to_le_bytes()); // version needed
		cd.extend_from_slice(&0u16.to_le_bytes()); // flags
		cd.extend_from_slice(&method.to_le_bytes());
		cd.extend_from_slice(&0u16.to_le_bytes()); // mod time
		cd.extend_from_slice(&0u16.to_le_bytes()); // mod date
		cd.extend_from_slice(&crc.to_le_bytes());
		cd.extend_from_slice(&comp_len.to_le_bytes());
		cd.extend_from_slice(&uncomp_len.to_le_bytes());
		cd.extend_from_slice(&name_len.to_le_bytes());
		cd.extend_from_slice(&0u16.to_le_bytes()); // extra len
		cd.extend_from_slice(&0u16.to_le_bytes()); // comment len
		cd.extend_from_slice(&0u16.to_le_bytes()); // disk start
		cd.extend_from_slice(&0u16.to_le_bytes()); // internal attrs
		cd.extend_from_slice(&0u32.to_le_bytes()); // external attrs
		cd.extend_from_slice(&offset.to_le_bytes());
		cd.extend_from_slice(name_bytes);
	}
	let cd_offset = out.len() as u32;
	let cd_size = cd.len() as u32;
	let count = entries.len() as u16;
	out.extend_from_slice(&cd);

	// EOCD
	out.extend_from_slice(&EOCD_SIG.to_le_bytes());
	out.extend_from_slice(&0u16.to_le_bytes()); // disk num
	out.extend_from_slice(&0u16.to_le_bytes()); // cd disk
	out.extend_from_slice(&count.to_le_bytes());
	out.extend_from_slice(&count.to_le_bytes());
	out.extend_from_slice(&cd_size.to_le_bytes());
	out.extend_from_slice(&cd_offset.to_le_bytes());
	out.extend_from_slice(&0u16.to_le_bytes()); // comment len

	std::fs::write(path, out).expect("test zip writes");
}

#[cfg(test)]
mod tests {
	use super::*;

	#[test]
	fn recognises_nested_and_flat_odis_zips_and_rejects_others() {
		let dir = tempfile::tempdir().unwrap();

		let nested = dir.path().join("SK37X.zip");
		write_test_zip(
			&nested,
			&[
				("SK37X/", b"", false),
				("SK37X/AStringData.data.gz", b"gz", false),
				("SK37X/0.0.0@BL_BCM.sd.key", b"k", true),
			],
		);
		assert!(is_archive(&nested));

		let flat = dir.path().join("flat.zip");
		write_test_zip(&flat, &[("AStringData.data", b"a", true), ("0.0.0@p.bv.key", b"k", false)]);
		assert!(is_archive(&flat));

		let vcds = dir.path().join("vcds-en.zip");
		write_test_zip(&vcds, &[("vcds-en/Labels/foo.lbl", b"x", true)]);
		assert!(!is_archive(&vcds));

		let bogus = dir.path().join("not-a-zip.zip");
		std::fs::write(&bogus, b"PK\x03\x04truncated").unwrap();
		assert!(!is_archive(&bogus));
	}

	#[test]
	fn unpack_extracts_stored_and_deflated_and_cleans_up_on_drop() {
		let dir = tempfile::tempdir().unwrap();
		let zip = dir.path().join("SK37X.zip");
		write_test_zip(
			&zip,
			&[
				("SK37X/", b"", false),
				("SK37X/AStringData.data", b"hello-stored", false),
				("SK37X/0.0.0@p.sd.key", b"hello-deflated-repeated-repeated-repeated", true),
			],
		);

		let extracted_root;
		let temp_path;
		{
			let (temp, root) = unpack(&zip).unwrap();
			temp_path = temp.path().to_path_buf();
			extracted_root = root;
			assert_eq!(extracted_root, temp_path.join("SK37X"));
			assert_eq!(std::fs::read(extracted_root.join("AStringData.data")).unwrap(), b"hello-stored");
			assert_eq!(
				std::fs::read(extracted_root.join("0.0.0@p.sd.key")).unwrap(),
				b"hello-deflated-repeated-repeated-repeated"
			);
		}
		assert!(!temp_path.exists(), "temporary directory must be deleted on drop");
	}

	#[test]
	fn refuses_path_traversal_entries() {
		let dir = tempfile::tempdir().unwrap();
		let zip = dir.path().join("evil.zip");
		write_test_zip(
			&zip,
			&[
				("AStringData.data", b"a", false),
				("0.0.0@p.sd.key", b"k", false),
				("../escape.txt", b"nope", false),
			],
		);
		let err = unpack(&zip).unwrap_err();
		assert!(matches!(err, Error::Format(_)), "{err:?}");
	}

	#[test]
	fn detects_corrupted_crc() {
		let dir = tempfile::tempdir().unwrap();
		let zip = dir.path().join("badcrc.zip");
		write_test_zip(&zip, &[("AStringData.data", b"good", false), ("0.0.0@p.sd.key", b"key", false)]);
		// Flip one byte in the stored payload "good".
		let mut raw = std::fs::read(&zip).unwrap();
		let pos = raw.windows(4).position(|w| w == b"good").unwrap();
		raw[pos] ^= 0xFF;
		std::fs::write(&zip, raw).unwrap();
		let err = unpack(&zip).unwrap_err();
		assert!(err.to_string().contains("CRC-32"), "{err}");
	}
}
