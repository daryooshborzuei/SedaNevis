use std::path::Path;

fn main() {
    for f in ["fa.tzf.gz", "en-ru-uk.tzf.gz", "silero_vad.onnx.gz", "tinylid.bin.gz"] {
        let p = format!("models/{f}");
        println!("cargo:rerun-if-changed={p}");
        if !Path::new(&p).exists() {
            panic!("{p} is missing: run scripts/get-models.ps1 (Windows) or scripts/get-models.sh first");
        }
    }
    println!("cargo:rerun-if-changed=assets");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        let mut r = winresource::WindowsResource::new();
        r.set_icon("assets/app.ico")
            .set_manifest_file("assets/app.manifest")
            .set("ProductName", "SedaNevis")
            .set("FileDescription", "SedaNevis - offline voice keyboard (Persian / English)")
            .set("CompanyName", "Daryoosh Borzuei")
            .set("LegalCopyright", "© 2027 Daryoosh Borzuei. Apache License 2.0");
        r.compile().expect("resource compiler");
    }
}
