#![no_main]

use gardelogstore_rust_core::GardeLogReader;
use libfuzzer_sys::fuzz_target;
use std::io::Write;

fuzz_target!(|data: &[u8]| {
    let path = std::env::temp_dir().join(format!("gardelogstore-fuzz-{}.glog", std::process::id()));
    if let Ok(mut file) = std::fs::File::create(&path) {
        if file.write_all(data).is_ok() {
            let _ = GardeLogReader::open(&path);
        }
    }
});
