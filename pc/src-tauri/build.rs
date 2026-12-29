fn main() {
    // tauri-build does not watch the icons, so a new logo would keep the old one in the exe
    println!("cargo:rerun-if-changed=icons");
    tauri_build::build()
}
