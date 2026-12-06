type Result<T> = std::result::Result<T, Box<dyn std::error::Error + Send + Sync>>;
use std::net::SocketAddr;

/// Kotlin sends comma-separated socket addresses, a link-local IPv6 one with a numeric scope; only the empty string
/// clears the list.
pub(crate) fn servers(list: &str) -> Result<Vec<SocketAddr>> {
    if list.is_empty() {
        return Ok(Vec::new());
    }
    Ok(list
        .split(',')
        .map(|item| item.trim().parse::<SocketAddr>())
        .collect::<std::result::Result<Vec<_>, _>>()?)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numeric_scopes_survive_normalization() {
        let list = "8.8.8.8:54,[2001:4860:4860::8888]:53,[fe80::1%3]:5353";
        let addrs = servers(list).unwrap();
        let expected: Vec<SocketAddr> = list.split(',').map(|s| s.parse().unwrap()).collect();
        assert_eq!(addrs, expected);
        assert_eq!(addrs[2].to_string(), "[fe80::1%3]:5353");
    }

    #[test]
    fn clearing_and_malformed_updates_are_distinct() {
        assert!(servers("").unwrap().is_empty());
        for invalid in [
            "garbage",
            "1.1.1.1:53,",
            "[fe80::1%]:53",
            "[fe80::1%lo]:53",
            "[fe80::1%3]:bad",
        ] {
            assert!(servers(invalid).is_err());
        }
    }
}
