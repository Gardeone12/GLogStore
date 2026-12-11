# gardelogstore

Read-only Rust reader for GardeLogStore binary format v1. The crate provides
typed errors, checksum and index verification, iteration, lookups, ranges and
tail reads. It has no third-party dependencies.

```sh
cargo add gardelogstore
```

```rust
use gardelogstore::{GardeLogError, GardeLogReader};

fn main() -> Result<(), GardeLogError> {
    let reader = GardeLogReader::open("logs/history.glog")?;
    println!("{} records", reader.metadata().len());
    Ok(())
}
```

The repository contains shared fixture tests and a separate cargo-fuzz package.
Run `cargo test` and `cargo clippy --all-targets -- -D warnings` in a checkout.
