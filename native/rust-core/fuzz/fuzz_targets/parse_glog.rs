#![no_main]

use glog::GlogReader;
use libfuzzer_sys::fuzz_target;
use std::io::Write;

fuzz_target!(|data: &[u8]| {
    let path = std::env::temp_dir().join(format!("glog-fuzz-{}.glog", std::process::id()));
    if let Ok(mut file) = std::fs::File::create(&path) {
        if file.write_all(data).is_ok() {
            let _ = GlogReader::open(&path);
        }
    }
});
