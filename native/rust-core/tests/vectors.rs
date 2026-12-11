use gardelogstore::{
    read_index, verify, verify_file, GardeLogIssueKind, GardeLogReader, GardeLogRecord,
};
use std::collections::BTreeSet;
use std::path::{Path, PathBuf};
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
                && name
                    .bytes()
                    .all(|byte| byte.is_ascii_lowercase() || byte.is_ascii_digit() || byte == b'-')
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
                columns[2]
                    .bytes()
                    .all(|byte| byte.is_ascii_uppercase() || byte.is_ascii_digit() || byte == b'_'),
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
    let reader = GardeLogReader::open(vectors("basic", "store.glog")).expect("parse basic GLOG");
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
    let reader = GardeLogReader::open(vectors("sparse-ids", "store.glog")).expect("parse sparse");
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

    let reader =
        Arc::new(GardeLogReader::open(vectors("basic", "store.glog")).expect("parse basic GLOG"));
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
