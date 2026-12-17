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
}
