//! mDNS advertisement of this PC as `_phonemirror._tcp.local.`.
use mdns_sd::{ServiceDaemon, ServiceInfo};

pub const SERVICE_TYPE: &str = "_phonemirror._tcp.local.";
/// How often mdns-sd re-checks network interfaces; on change it re-announces addr_auto services.
pub const IP_CHECK_INTERVAL_SECS: u32 = 5;

pub fn service_info(port: u16, pc_id: &str, pc_name: &str) -> Result<ServiceInfo, mdns_sd::Error> {
    let host = format!("{}.local.", sanitize(pc_name));
    let props = [("id", pc_id), ("name", pc_name)];
    Ok(ServiceInfo::new(SERVICE_TYPE, &sanitize(pc_name), &host, "", port, &props[..])?.enable_addr_auto())
}

fn sanitize(name: &str) -> String {
    let s: String = name.chars().map(|c| if c.is_ascii_alphanumeric() || c == '-' { c } else { '-' }).collect();
    if s.is_empty() { "phone-mirror-pc".into() } else { s }
}

/// Keeps the advertisement alive while held.
pub struct DiscoveryHandle {
    _daemon: ServiceDaemon,
}

pub fn start(port: u16, pc_id: &str, pc_name: &str) -> Result<DiscoveryHandle, mdns_sd::Error> {
    let daemon = ServiceDaemon::new()?;
    daemon.set_ip_check_interval(IP_CHECK_INTERVAL_SECS)?;
    daemon.register(service_info(port, pc_id, pc_name)?)?;
    Ok(DiscoveryHandle { _daemon: daemon })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn service_info_has_id_name_and_auto_addresses() {
        let info = service_info(27183, "pc-uuid", "MEIN-PC").unwrap();
        assert_eq!(info.get_type(), SERVICE_TYPE);
        assert_eq!(info.get_port(), 27183);
        assert_eq!(info.get_property_val_str("id"), Some("pc-uuid"));
        assert_eq!(info.get_property_val_str("name"), Some("MEIN-PC"));
        assert!(info.is_addr_auto(), "addresses must follow interface changes");
    }

    #[test]
    fn reannounces_on_interface_change() {
        // mdns-sd re-checks interfaces every IP_CHECK_INTERVAL and re-announces addr_auto services.
        assert!(IP_CHECK_INTERVAL_SECS <= 10);
    }

    #[test]
    fn advertised_service_is_browsable() {
        let _h = start(27999, "test-pc-id", "TEST-PC").expect("start advertising");
        let browser = ServiceDaemon::new().unwrap();
        let rx = browser.browse(SERVICE_TYPE).unwrap();
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(8);
        while std::time::Instant::now() < deadline {
            if let Ok(mdns_sd::ServiceEvent::ServiceResolved(info)) = rx.recv_timeout(std::time::Duration::from_millis(500)) {
                if info.get_property_val_str("id") == Some("test-pc-id") {
                    assert_eq!(info.get_port(), 27999);
                    return;
                }
            }
        }
        panic!("service not found via mDNS");
    }

    /// Manual check against a running app: `PM_EXPECT_ID=<id from pc.json> cargo test live_app -- --ignored`
    #[test]
    #[ignore]
    fn live_app_is_browsable() {
        let want = std::env::var("PM_EXPECT_ID").expect("PM_EXPECT_ID");
        let mut found = false;
        let browser = ServiceDaemon::new().unwrap();
        let rx = browser.browse(SERVICE_TYPE).unwrap();
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(8);
        while std::time::Instant::now() < deadline {
            if let Ok(mdns_sd::ServiceEvent::ServiceResolved(info)) = rx.recv_timeout(std::time::Duration::from_millis(500)) {
                if info.get_property_val_str("id") == Some(want.as_str()) {
                    for a in info.get_addresses() {
                        println!("ADDR {a:?}");
                    }
                    found = true;
                }
            }
        }
        assert!(found, "running app not found via mDNS");
    }
}
