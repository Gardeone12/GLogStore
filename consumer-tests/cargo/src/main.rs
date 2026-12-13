use glog::GlogReader;
use std::path::PathBuf;

fn main() -> Result<(), glog::GlogError> {
    let path = PathBuf::from(std::env::args_os().nth(1).expect("fixture directory"));
    let reader = GlogReader::open(path.join("store.glog"))?;
    assert_eq!(reader.metadata().len(), 2);
    assert_eq!(
        reader.read_by_id(1)?.expect("first record").payload,
        b"hello"
    );
    Ok(())
}
