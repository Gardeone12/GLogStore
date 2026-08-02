//! Safe read-only parser for GardeLogStore format v1.

use std::error::Error;
use std::fmt::{Display, Formatter};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;
use std::sync::{Mutex, MutexGuard};

const HEADER_BYTES: u64 = 8;
const INDEX_ENTRY_BYTES: u64 = 36;
const MIN_STORED_RECORD_BYTES: i32 = 32;
const MAX_PAYLOAD_BYTES: usize = 256 * 1024 * 1024;

#[derive(Debug)]
pub enum GardeLogError {
    InvalidArgument(&'static str),
    Io(std::io::Error),
    BadMagic,
    HeaderTruncated,
    UnsupportedVersion(i32),
    Truncated {
        offset: u64,
    },
    InvalidLength {
        offset: u64,
        length: i64,
    },
    InvalidId {
        offset: u64,
        id: i64,
    },
    DuplicateId {
        offset: u64,
        id: i64,
    },
    NonMonotonicId {
        offset: u64,
        id: i64,
        previous_id: i64,
    },
    CrcMismatch {
        offset: u64,
    },
    InvalidIndex {
        ordinal: u64,
        message: &'static str,
    },
    Overflow,
}

impl Display for GardeLogError {
    fn fmt(&self, formatter: &mut Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::InvalidArgument(message) => write!(formatter, "invalid argument: {message}"),
            Self::Io(error) => write!(formatter, "I/O error: {error}"),
            Self::BadMagic => formatter.write_str("invalid file magic"),
            Self::HeaderTruncated => formatter.write_str("file header is truncated"),
            Self::UnsupportedVersion(version) => {
                write!(formatter, "unsupported format version {version}")
            }
            Self::Truncated { offset } => write!(formatter, "truncated data at offset {offset}"),
            Self::InvalidLength { offset, length } => {
                write!(formatter, "invalid length {length} at offset {offset}")
            }
            Self::InvalidId { offset, id } => {
                write!(formatter, "invalid id {id} at offset {offset}")
            }
            Self::DuplicateId { offset, id } => {
                write!(formatter, "duplicate id {id} at offset {offset}")
            }
            Self::NonMonotonicId {
                offset,
                id,
                previous_id,
            } => write!(
                formatter,
                "non-monotonic id {id} after {previous_id} at offset {offset}"
            ),
            Self::CrcMismatch { offset } => write!(formatter, "CRC32 mismatch at offset {offset}"),
            Self::InvalidIndex { ordinal, message } => {
                write!(formatter, "invalid index entry {ordinal}: {message}")
            }
            Self::Overflow => formatter.write_str("integer overflow while parsing"),
        }
    }
}

impl Error for GardeLogError {}

impl From<std::io::Error> for GardeLogError {
    fn from(value: std::io::Error) -> Self {
        Self::Io(value)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GardeLogRecord {
    pub id: i64,
    pub timestamp_millis: i64,
    pub record_type: i32,
    pub flags: i32,
    pub payload: Vec<u8>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GardeLogRecordMeta {
    pub id: i64,
    pub timestamp_millis: i64,
    pub record_type: i32,
    pub flags: i32,
    pub offset: u64,
    pub length: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GardeLogVerifyResult {
    pub ok: bool,
    pub issue_kind: GardeLogIssueKind,
    pub record_count: u64,
    pub index_entry_count: u64,
    pub issues: Vec<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GardeLogIssueKind {
    None,
    InvalidMagic,
    UnsupportedVersion,
    InvalidId,
    DuplicateId,
    NonMonotonicId,
    PartialLastRecord,
    InvalidLength,
    CrcMismatch,
    IndexCorrupt,
    IndexOutOfSync,
}

impl GardeLogIssueKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::None => "NONE",
            Self::InvalidMagic => "INVALID_MAGIC",
            Self::UnsupportedVersion => "UNSUPPORTED_VERSION",
            Self::InvalidId => "INVALID_ID",
            Self::DuplicateId => "DUPLICATE_ID",
            Self::NonMonotonicId => "NON_MONOTONIC_ID",
            Self::PartialLastRecord => "PARTIAL_LAST_RECORD",
            Self::InvalidLength => "INVALID_LENGTH",
            Self::CrcMismatch => "CRC_MISMATCH",
            Self::IndexCorrupt => "INDEX_CORRUPT",
            Self::IndexOutOfSync => "INDEX_OUT_OF_SYNC",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GardeLogStatus {
    Ok,
    InvalidArgument,
    IoError,
    BadMagic,
    Unsupported,
    Corrupt,
}

pub struct GardeLogReader {
    file: Mutex<File>,
    file_size: u64,
    metadata: Vec<GardeLogRecordMeta>,
}

impl GardeLogReader {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, GardeLogError> {
        let path = path.as_ref();
        let mut file = File::open(path)?;
        validate_header(&mut file, *b"GLOG")?;
        let file_size = file.metadata()?.len();
        let mut offset = HEADER_BYTES;
        let mut metadata = Vec::new();
        let mut previous_id = 0_i64;
        while offset < file_size {
            let (record, meta) = read_record_at(&mut file, offset, file_size)?;
            if record.id == previous_id {
                return Err(GardeLogError::DuplicateId {
                    offset,
                    id: record.id,
                });
            }
            if record.id < previous_id {
                return Err(GardeLogError::NonMonotonicId {
                    offset,
                    id: record.id,
                    previous_id,
                });
            }
            previous_id = record.id;
            offset = offset
                .checked_add(u64::from(meta.length))
                .ok_or(GardeLogError::Overflow)?;
            metadata.push(meta);
        }
        Ok(Self {
            file: Mutex::new(file),
            file_size,
            metadata,
        })
    }

    pub fn metadata(&self) -> &[GardeLogRecordMeta] {
        &self.metadata
    }

    pub fn read_by_id(&self, id: i64) -> Result<Option<GardeLogRecord>, GardeLogError> {
        let position = self.metadata.binary_search_by_key(&id, |meta| meta.id);
        match position {
            Ok(index) => {
                let mut file = lock_file(&self.file)?;
                read_meta(
                    &mut file,
                    self.file_size,
                    &self.metadata[index],
                    index as u64,
                )
                .map(Some)
            }
            Err(_) => Ok(None),
        }
    }

    pub fn read_range(
        &self,
        start_id: i64,
        limit: usize,
    ) -> Result<Vec<GardeLogRecord>, GardeLogError> {
        let start = self.metadata.partition_point(|meta| meta.id < start_id);
        let mut file = lock_file(&self.file)?;
        self.metadata[start..]
            .iter()
            .take(limit)
            .enumerate()
            .map(|(relative, meta)| {
                read_meta(&mut file, self.file_size, meta, (start + relative) as u64)
            })
            .collect()
    }

    pub fn read_last(&self, limit: usize) -> Result<Vec<GardeLogRecord>, GardeLogError> {
        let start = self.metadata.len().saturating_sub(limit);
        let mut file = lock_file(&self.file)?;
        self.metadata[start..]
            .iter()
            .enumerate()
            .map(|(relative, meta)| {
                read_meta(&mut file, self.file_size, meta, (start + relative) as u64)
            })
            .collect()
    }

    pub fn iter(&self) -> Result<GardeLogIterator<'_>, GardeLogError> {
        Ok(GardeLogIterator {
            file: &self.file,
            file_size: self.file_size,
            metadata: self.metadata.iter().enumerate(),
        })
    }
}

pub struct GardeLogIterator<'a> {
    file: &'a Mutex<File>,
    file_size: u64,
    metadata: std::iter::Enumerate<std::slice::Iter<'a, GardeLogRecordMeta>>,
}

impl Iterator for GardeLogIterator<'_> {
    type Item = Result<GardeLogRecord, GardeLogError>;

    fn next(&mut self) -> Option<Self::Item> {
        let (ordinal, meta) = self.metadata.next()?;
        let mut file = match lock_file(self.file) {
            Ok(file) => file,
            Err(error) => return Some(Err(error)),
        };
        Some(read_meta(&mut file, self.file_size, meta, ordinal as u64))
    }
}

fn lock_file(file: &Mutex<File>) -> Result<MutexGuard<'_, File>, GardeLogError> {
    file.lock()
        .map_err(|_| GardeLogError::Io(std::io::Error::other("reader file lock is poisoned")))
}

fn read_meta(
    file: &mut File,
    file_size: u64,
    meta: &GardeLogRecordMeta,
    ordinal: u64,
) -> Result<GardeLogRecord, GardeLogError> {
    let (record, actual) = read_record_at(file, meta.offset, file_size)?;
    if &actual != meta {
        return Err(GardeLogError::InvalidIndex {
            ordinal,
            message: "iterator metadata does not match the GLOG record",
        });
    }
    Ok(record)
}

pub fn read_index(path: impl AsRef<Path>) -> Result<Vec<GardeLogRecordMeta>, GardeLogError> {
    let mut file = File::open(path)?;
    validate_header(&mut file, *b"GIDX")?;
    let size = file.metadata()?.len();
    let bytes = size
        .checked_sub(HEADER_BYTES)
        .ok_or(GardeLogError::Overflow)?;
    if bytes % INDEX_ENTRY_BYTES != 0 {
        return Err(GardeLogError::InvalidLength {
            offset: HEADER_BYTES,
            length: i64::try_from(bytes).map_err(|_| GardeLogError::Overflow)?,
        });
    }
    let count = bytes / INDEX_ENTRY_BYTES;
    let capacity = usize::try_from(count).map_err(|_| GardeLogError::Overflow)?;
    let mut entries = Vec::with_capacity(capacity);
    let mut previous_id = 0_i64;
    let mut previous_end = HEADER_BYTES;
    for ordinal in 0..count {
        let mut bytes = [0_u8; INDEX_ENTRY_BYTES as usize];
        file.read_exact(&mut bytes)
            .map_err(|error| map_truncated(error, file.stream_position().unwrap_or(0)))?;
        let meta = GardeLogRecordMeta {
            id: i64::from_be_bytes(
                bytes[0..8]
                    .try_into()
                    .map_err(|_| GardeLogError::Overflow)?,
            ),
            timestamp_millis: i64::from_be_bytes(
                bytes[8..16]
                    .try_into()
                    .map_err(|_| GardeLogError::Overflow)?,
            ),
            record_type: i32::from_be_bytes(
                bytes[16..20]
                    .try_into()
                    .map_err(|_| GardeLogError::Overflow)?,
            ),
            flags: i32::from_be_bytes(
                bytes[20..24]
                    .try_into()
                    .map_err(|_| GardeLogError::Overflow)?,
            ),
            offset: u64::try_from(i64::from_be_bytes(
                bytes[24..32]
                    .try_into()
                    .map_err(|_| GardeLogError::Overflow)?,
            ))
            .map_err(|_| GardeLogError::InvalidIndex {
                ordinal,
                message: "negative offset",
            })?,
            length: u32::try_from(i32::from_be_bytes(
                bytes[32..36]
                    .try_into()
                    .map_err(|_| GardeLogError::Overflow)?,
            ))
            .map_err(|_| GardeLogError::InvalidIndex {
                ordinal,
                message: "negative length",
            })?,
        };
        let end = meta
            .offset
            .checked_add(u64::from(meta.length))
            .ok_or(GardeLogError::Overflow)?;
        if meta.id <= previous_id || meta.offset != previous_end || meta.length < 36 {
            return Err(GardeLogError::InvalidIndex {
                ordinal,
                message: "ids, offsets, or lengths are unsafe",
            });
        }
        previous_id = meta.id;
        previous_end = end;
        entries.push(meta);
    }
    Ok(entries)
}

pub fn verify(log_path: impl AsRef<Path>, index_path: impl AsRef<Path>) -> GardeLogVerifyResult {
    let reader = GardeLogReader::open(log_path);
    let index = read_index(index_path);
    let mut issues = Vec::new();
    let mut issue_kind = GardeLogIssueKind::None;
    let records = match reader {
        Ok(reader) => reader.metadata,
        Err(error) => {
            issue_kind = classify_log_error(&error);
            issues.push(error.to_string());
            Vec::new()
        }
    };
    let index_entries = match index {
        Ok(entries) => entries,
        Err(error) => {
            if issue_kind == GardeLogIssueKind::None {
                issue_kind = GardeLogIssueKind::IndexCorrupt;
            }
            issues.push(error.to_string());
            Vec::new()
        }
    };
    if issues.is_empty() && records != index_entries {
        issue_kind = GardeLogIssueKind::IndexOutOfSync;
        issues.push("index entries do not match GLOG records".to_owned());
    }
    GardeLogVerifyResult {
        ok: issues.is_empty(),
        issue_kind,
        record_count: records.len() as u64,
        index_entry_count: index_entries.len() as u64,
        issues,
    }
}

pub fn read_magic(path: &str) -> Result<[u8; 4], GardeLogStatus> {
    if path.trim().is_empty() {
        return Err(GardeLogStatus::InvalidArgument);
    }
    let mut file = File::open(path).map_err(|_| GardeLogStatus::IoError)?;
    let mut magic = [0_u8; 4];
    file.read_exact(&mut magic)
        .map_err(|_| GardeLogStatus::IoError)?;
    Ok(magic)
}

pub fn verify_file(path: &str) -> GardeLogVerifyResult {
    let result = match read_magic(path) {
        Ok(magic) if magic == *b"GLOG" => {
            GardeLogReader::open(path).map(|reader| (reader.metadata.len() as u64, 0))
        }
        Ok(magic) if magic == *b"GIDX" => read_index(path).map(|entries| (0, entries.len() as u64)),
        Ok(_) => Err(GardeLogError::BadMagic),
        Err(_) => Err(GardeLogError::InvalidArgument("path cannot be opened")),
    };
    match result {
        Ok((record_count, index_entry_count)) => GardeLogVerifyResult {
            ok: true,
            issue_kind: GardeLogIssueKind::None,
            record_count,
            index_entry_count,
            issues: Vec::new(),
        },
        Err(error) => GardeLogVerifyResult {
            ok: false,
            issue_kind: classify_file_error(&error),
            record_count: 0,
            index_entry_count: 0,
            issues: vec![error.to_string()],
        },
    }
}

fn classify_log_error(error: &GardeLogError) -> GardeLogIssueKind {
    match error {
        GardeLogError::BadMagic => GardeLogIssueKind::InvalidMagic,
        GardeLogError::HeaderTruncated => GardeLogIssueKind::InvalidMagic,
        GardeLogError::UnsupportedVersion(_) => GardeLogIssueKind::UnsupportedVersion,
        GardeLogError::Truncated { .. } => GardeLogIssueKind::PartialLastRecord,
        GardeLogError::InvalidLength { .. } | GardeLogError::Overflow => {
            GardeLogIssueKind::InvalidLength
        }
        GardeLogError::InvalidId { .. } => GardeLogIssueKind::InvalidId,
        GardeLogError::DuplicateId { .. } => GardeLogIssueKind::DuplicateId,
        GardeLogError::NonMonotonicId { .. } => GardeLogIssueKind::NonMonotonicId,
        GardeLogError::CrcMismatch { .. } => GardeLogIssueKind::CrcMismatch,
        GardeLogError::InvalidIndex { .. } => GardeLogIssueKind::IndexCorrupt,
        GardeLogError::InvalidArgument(_) | GardeLogError::Io(_) => GardeLogIssueKind::InvalidMagic,
    }
}

fn classify_file_error(error: &GardeLogError) -> GardeLogIssueKind {
    match error {
        GardeLogError::InvalidIndex { .. } => GardeLogIssueKind::IndexCorrupt,
        _ => classify_log_error(error),
    }
}

fn validate_header(file: &mut File, expected_magic: [u8; 4]) -> Result<(), GardeLogError> {
    file.seek(SeekFrom::Start(0))?;
    let mut header = [0_u8; HEADER_BYTES as usize];
    file.read_exact(&mut header).map_err(|error| {
        if error.kind() == std::io::ErrorKind::UnexpectedEof {
            GardeLogError::HeaderTruncated
        } else {
            GardeLogError::Io(error)
        }
    })?;
    if header[0..4] != expected_magic {
        return Err(GardeLogError::BadMagic);
    }
    let version = i32::from_be_bytes(
        header[4..8]
            .try_into()
            .map_err(|_| GardeLogError::Overflow)?,
    );
    if version != 1 {
        return Err(GardeLogError::UnsupportedVersion(version));
    }
    Ok(())
}

fn read_record_at(
    file: &mut File,
    offset: u64,
    file_size: u64,
) -> Result<(GardeLogRecord, GardeLogRecordMeta), GardeLogError> {
    if offset < HEADER_BYTES || offset > file_size {
        return Err(GardeLogError::InvalidLength { offset, length: 0 });
    }
    file.seek(SeekFrom::Start(offset))?;
    let mut length_bytes = [0_u8; 4];
    file.read_exact(&mut length_bytes)
        .map_err(|error| map_truncated(error, offset))?;
    let stored_length = i32::from_be_bytes(length_bytes);
    if stored_length < MIN_STORED_RECORD_BYTES {
        return Err(GardeLogError::InvalidLength {
            offset,
            length: i64::from(stored_length),
        });
    }
    let stored_usize = usize::try_from(stored_length).map_err(|_| GardeLogError::Overflow)?;
    if stored_usize > MAX_PAYLOAD_BYTES + MIN_STORED_RECORD_BYTES as usize {
        return Err(GardeLogError::InvalidLength {
            offset,
            length: i64::from(stored_length),
        });
    }
    let total = u64::try_from(stored_usize.checked_add(4).ok_or(GardeLogError::Overflow)?)
        .map_err(|_| GardeLogError::Overflow)?;
    if offset.checked_add(total).ok_or(GardeLogError::Overflow)? > file_size {
        return Err(GardeLogError::Truncated { offset });
    }
    let mut body = vec![0_u8; stored_usize];
    file.read_exact(&mut body)
        .map_err(|error| map_truncated(error, offset + 4))?;
    let id = i64::from_be_bytes(body[0..8].try_into().map_err(|_| GardeLogError::Overflow)?);
    if id <= 0 {
        return Err(GardeLogError::InvalidId { offset, id });
    }
    let timestamp_millis = i64::from_be_bytes(
        body[8..16]
            .try_into()
            .map_err(|_| GardeLogError::Overflow)?,
    );
    let record_type = i32::from_be_bytes(
        body[16..20]
            .try_into()
            .map_err(|_| GardeLogError::Overflow)?,
    );
    let flags = i32::from_be_bytes(
        body[20..24]
            .try_into()
            .map_err(|_| GardeLogError::Overflow)?,
    );
    let payload_length = i32::from_be_bytes(
        body[24..28]
            .try_into()
            .map_err(|_| GardeLogError::Overflow)?,
    );
    let payload_usize =
        usize::try_from(payload_length).map_err(|_| GardeLogError::InvalidLength {
            offset,
            length: i64::from(payload_length),
        })?;
    if payload_usize > MAX_PAYLOAD_BYTES || stored_usize != payload_usize + 32 {
        return Err(GardeLogError::InvalidLength {
            offset,
            length: i64::from(payload_length),
        });
    }
    let checksum = u32::from_be_bytes(
        body[stored_usize - 4..stored_usize]
            .try_into()
            .map_err(|_| GardeLogError::Overflow)?,
    );
    if crc32(&body[..stored_usize - 4]) != checksum {
        return Err(GardeLogError::CrcMismatch { offset });
    }
    let record = GardeLogRecord {
        id,
        timestamp_millis,
        record_type,
        flags,
        payload: body[28..28 + payload_usize].to_vec(),
    };
    let meta = GardeLogRecordMeta {
        id,
        timestamp_millis,
        record_type,
        flags,
        offset,
        length: u32::try_from(total).map_err(|_| GardeLogError::Overflow)?,
    };
    Ok((record, meta))
}

fn map_truncated(error: std::io::Error, offset: u64) -> GardeLogError {
    if error.kind() == std::io::ErrorKind::UnexpectedEof {
        GardeLogError::Truncated { offset }
    } else {
        GardeLogError::Io(error)
    }
}

fn crc32(bytes: &[u8]) -> u32 {
    let mut crc = 0xffff_ffff_u32;
    for byte in bytes {
        crc ^= u32::from(*byte);
        for _ in 0..8 {
            let mask = 0_u32.wrapping_sub(crc & 1);
            crc = (crc >> 1) ^ (0xedb8_8320 & mask);
        }
    }
    !crc
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::BTreeSet;
    use std::path::PathBuf;
    use std::sync::{Arc, Barrier};
    use std::thread;

    struct ExpectedVector {
        valid: bool,
        expected_error: Option<String>,
        records: Vec<GardeLogRecord>,
    }

    struct ManifestEntry {
        name: String,
        valid: bool,
        expected_error: Option<String>,
    }

    fn vector_root() -> PathBuf {
        Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../..")
            .join("test-vectors")
    }

    fn vectors(name: &str, file: &str) -> PathBuf {
        vector_root().join(name).join(file)
    }

    fn manifest() -> Vec<ManifestEntry> {
        let root = vector_root();
        let text = std::fs::read_to_string(root.join("manifest.tsv")).expect("manifest.tsv");
        let mut names = BTreeSet::new();
        let mut entries = Vec::new();
        for (line_number, line) in text.lines().enumerate() {
            if line.is_empty() || line.starts_with('#') {
                continue;
            }
            let columns: Vec<&str> = line.split('\t').collect();
            assert_eq!(columns.len(), 3, "manifest line {}", line_number + 1);
            let name = columns[0];
            assert!(
                !name.is_empty()
                    && name.bytes().all(|byte| byte.is_ascii_lowercase()
                        || byte.is_ascii_digit()
                        || byte == b'-')
                    && !name.starts_with('-')
                    && !name.ends_with('-'),
                "unsafe manifest vector name {name}"
            );
            assert!(
                names.insert(name.to_owned()),
                "duplicate manifest vector {name}"
            );
            let valid = match columns[1] {
                "true" => true,
                "false" => false,
                value => panic!("invalid manifest boolean {value}"),
            };
            let expected_error = if columns[2] == "-" {
                assert!(valid, "invalid vector {name} must declare an error");
                None
            } else {
                assert!(!valid, "valid vector {name} must use '-' as its error");
                assert!(
                    columns[2].bytes().all(|byte| byte.is_ascii_uppercase()
                        || byte.is_ascii_digit()
                        || byte == b'_'),
                    "invalid manifest error {}",
                    columns[2]
                );
                Some(columns[2].to_owned())
            };
            entries.push(ManifestEntry {
                name: name.to_owned(),
                valid,
                expected_error,
            });
        }

        let fixture_directories: BTreeSet<String> = std::fs::read_dir(&root)
            .expect("test-vectors directory")
            .filter_map(Result::ok)
            .filter(|entry| entry.path().is_dir() && entry.path().join("expected.json").is_file())
            .map(|entry| entry.file_name().to_string_lossy().into_owned())
            .collect();
        assert_eq!(
            names, fixture_directories,
            "manifest must register every real fixture directory"
        );
        entries
    }

    fn parse_i64_prefix(text: &str) -> (i64, &str) {
        let end = text
            .find(|value: char| value != '-' && !value.is_ascii_digit())
            .unwrap_or(text.len());
        (text[..end].parse().expect("integer"), &text[end..])
    }

    fn decode_base64(text: &str) -> Vec<u8> {
        fn value(byte: u8) -> u32 {
            match byte {
                b'A'..=b'Z' => u32::from(byte - b'A'),
                b'a'..=b'z' => u32::from(byte - b'a' + 26),
                b'0'..=b'9' => u32::from(byte - b'0' + 52),
                b'+' => 62,
                b'/' => 63,
                _ => panic!("invalid base64"),
            }
        }
        let mut output = Vec::new();
        for chunk in text.as_bytes().chunks(4) {
            assert_eq!(chunk.len(), 4);
            let bits = (value(chunk[0]) << 18)
                | (value(chunk[1]) << 12)
                | (if chunk[2] == b'=' { 0 } else { value(chunk[2]) } << 6)
                | if chunk[3] == b'=' { 0 } else { value(chunk[3]) };
            output.push((bits >> 16) as u8);
            if chunk[2] != b'=' {
                output.push((bits >> 8) as u8);
            }
            if chunk[3] != b'=' {
                output.push(bits as u8);
            }
        }
        output
    }

    fn expected(name: &str) -> ExpectedVector {
        let json = std::fs::read_to_string(vectors(name, "expected.json")).expect("expected.json");
        let valid = json.contains("\"valid\":true");
        let error_start =
            json.find("\"expectedError\":").expect("expectedError") + "\"expectedError\":".len();
        let error_tail = &json[error_start..];
        let expected_error = if let Some(quoted) = error_tail.strip_prefix('"') {
            Some(quoted[..quoted.find('"').expect("closing error quote")].to_owned())
        } else {
            assert!(error_tail.starts_with("null"));
            None
        };
        let mut records = Vec::new();
        for record_text in json.split("{\"id\":").skip(1) {
            let (id, tail) = parse_i64_prefix(record_text);
            let tail = tail
                .strip_prefix(",\"timestampMillis\":")
                .expect("timestamp");
            let (timestamp_millis, tail) = parse_i64_prefix(tail);
            let tail = tail.strip_prefix(",\"type\":").expect("type");
            let (record_type, tail) = parse_i64_prefix(tail);
            let tail = tail.strip_prefix(",\"flags\":").expect("flags");
            let (flags, tail) = parse_i64_prefix(tail);
            let tail = tail
                .strip_prefix(",\"payloadBase64\":\"")
                .expect("payloadBase64");
            let payload_end = tail.find('"').expect("payload quote");
            records.push(GardeLogRecord {
                id,
                timestamp_millis,
                record_type: i32::try_from(record_type).expect("type range"),
                flags: i32::try_from(flags).expect("flags range"),
                payload: decode_base64(&tail[..payload_end]),
            });
        }
        ExpectedVector {
            valid,
            expected_error,
            records,
        }
    }

    #[test]
    fn all_shared_vectors_match_expected_json() {
        for entry in manifest() {
            let name = entry.name.as_str();
            let expected = expected(name);
            assert_eq!(expected.valid, entry.valid, "{name} manifest validity");
            assert_eq!(
                expected.expected_error, entry.expected_error,
                "{name} manifest expected error"
            );
            let verification = verify(vectors(name, "store.glog"), vectors(name, "store.gidx"));
            assert_eq!(verification.ok, expected.valid, "{name}");
            if expected.valid {
                assert_eq!(verification.issue_kind, GardeLogIssueKind::None, "{name}");
                let reader = GardeLogReader::open(vectors(name, "store.glog")).expect("valid GLOG");
                let actual: Vec<GardeLogRecord> = reader
                    .iter()
                    .expect("iterator")
                    .collect::<Result<_, _>>()
                    .expect("records");
                assert_eq!(actual, expected.records, "{name} sequential GLOG");
                let index = read_index(vectors(name, "store.gidx")).expect("valid GIDX");
                assert_eq!(index.len(), expected.records.len(), "{name} GIDX count");
                for (meta, record) in index.iter().zip(expected.records.iter()) {
                    assert_eq!(meta.id, record.id, "{name} id");
                    assert_eq!(
                        meta.timestamp_millis, record.timestamp_millis,
                        "{name} timestamp"
                    );
                    assert_eq!(meta.record_type, record.record_type, "{name} type");
                    assert_eq!(meta.flags, record.flags, "{name} flags");
                }
            } else {
                assert_eq!(
                    verification.issue_kind.as_str(),
                    expected.expected_error.as_deref().expect("expected error"),
                    "{name}: {:?}",
                    verification.issues
                );
            }
        }
    }

    #[test]
    fn parses_basic_shared_vector() {
        let reader =
            GardeLogReader::open(vectors("basic", "store.glog")).expect("parse basic GLOG");
        let records = reader.read_range(1, 10).expect("read records");
        assert_eq!(records.len(), 2);
        assert_eq!(records[0].payload, b"hello");
        assert_eq!(records[1].id, 2);
        assert!(
            verify(
                vectors("basic", "store.glog"),
                vectors("basic", "store.gidx")
            )
            .ok
        );
    }

    #[test]
    fn rejects_corrupt_shared_vectors() {
        for name in ["corrupted", "partial-tail", "invalid-crc", "invalid-length"] {
            assert!(
                GardeLogReader::open(vectors(name, "store.glog")).is_err(),
                "{name}"
            );
        }
        assert!(
            !verify(
                vectors("invalid-index", "store.glog"),
                vectors("invalid-index", "store.gidx")
            )
            .ok
        );
    }

    #[test]
    fn reads_sparse_ids_and_iterator() {
        let reader =
            GardeLogReader::open(vectors("sparse-ids", "store.glog")).expect("parse sparse");
        assert!(reader.read_by_id(2).expect("lookup").is_none());
        assert_eq!(
            reader.read_by_id(10).expect("lookup").expect("record").id,
            10
        );
        let ids: Vec<i64> = reader
            .iter()
            .expect("iterator")
            .map(|record| record.expect("record").id)
            .collect();
        assert_eq!(ids, [1, 10, 1000]);
    }

    #[test]
    fn parallel_lookup_range_tail_and_iteration_are_consistent() {
        const WORKERS: usize = 8;
        const ITERATIONS: usize = 250;

        let reader = Arc::new(
            GardeLogReader::open(vectors("basic", "store.glog")).expect("parse basic GLOG"),
        );
        let barrier = Arc::new(Barrier::new(WORKERS));
        let workers: Vec<_> = (0..WORKERS)
            .map(|_| {
                let reader = Arc::clone(&reader);
                let barrier = Arc::clone(&barrier);
                thread::spawn(move || {
                    barrier.wait();
                    for _ in 0..ITERATIONS {
                        let first = reader
                            .read_by_id(1)
                            .expect("parallel lookup")
                            .expect("record 1");
                        assert_eq!(first.payload, b"hello");

                        let range = reader.read_range(1, 2).expect("parallel range");
                        assert_eq!(
                            range.iter().map(|record| record.id).collect::<Vec<_>>(),
                            [1, 2]
                        );

                        let tail = reader.read_last(1).expect("parallel tail");
                        assert_eq!(tail.len(), 1);
                        assert_eq!(tail[0].id, 2);

                        let iterated = reader
                            .iter()
                            .expect("parallel iterator")
                            .map(|record| record.expect("parallel iterated record").id)
                            .collect::<Vec<_>>();
                        assert_eq!(iterated, [1, 2]);
                    }
                })
            })
            .collect();

        for worker in workers {
            worker.join().expect("parallel reader worker");
        }
    }

    #[test]
    fn verify_file_counts_glog_records_only() {
        let path = vectors("basic", "store.glog");
        let result = verify_file(path.to_str().expect("UTF-8 path"));
        assert!(result.ok);
        assert_eq!(result.record_count, 2);
        assert_eq!(result.index_entry_count, 0);
    }

    #[test]
    fn verify_file_counts_gidx_entries_only() {
        let path = vectors("basic", "store.gidx");
        let result = verify_file(path.to_str().expect("UTF-8 path"));
        assert!(result.ok);
        assert_eq!(result.record_count, 0);
        assert_eq!(result.index_entry_count, 2);
    }

    #[test]
    fn arbitrary_mutations_never_panic() {
        let original = std::fs::read(vectors("basic", "store.glog")).expect("read vector");
        let path = std::env::temp_dir().join(format!(
            "gardelogstore-rust-property-{}-{}.glog",
            std::process::id(),
            original.len()
        ));
        let mut state = 0x4d59_5df4_d0f3_3173_u64;
        for iteration in 0..256_usize {
            let mut mutated = original.clone();
            state ^= state << 13;
            state ^= state >> 7;
            state ^= state << 17;
            let position = (state as usize) % mutated.len();
            mutated[position] ^= (iteration as u8).wrapping_add(1);
            std::fs::write(&path, mutated).expect("write mutation");
            let outcome = std::panic::catch_unwind(|| GardeLogReader::open(&path));
            assert!(outcome.is_ok(), "parser panicked for mutation {iteration}");
        }
        let _ = std::fs::remove_file(path);
    }
}
