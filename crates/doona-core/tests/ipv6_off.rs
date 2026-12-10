//! With IPv6 turned off, honk answers the tunnel's AAAA questions itself; on again, it asks for them.

mod common;

use common::TempDir;
use doonacore::engine::{self, Options};
use honk_outbound::util::SocketProtector;
use std::io;
use std::net::UdpSocket;
use std::os::fd::{AsFd, RawFd};
use std::os::unix::net::UnixDatagram;
use std::sync::Arc;
use std::time::Duration;

struct Allow;
impl SocketProtector for Allow {
    fn protect(&self, _: RawFd) -> io::Result<()> {
        Ok(())
    }
}

/// `example.com`, AAAA, as the application asks and as honk passes it on.
const QUESTION: &[u8] = b"\x07example\x03com\x00\x00\x1c\x00\x01";

/// An application's question to the tun's resolver. IPv4 permits a zero UDP checksum.
fn ask(tun: &UnixDatagram) {
    let dns = [
        &b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00"[..],
        QUESTION,
    ]
    .concat();
    let udp = 8 + dns.len() as u8;
    let mut ip = vec![
        0x45,
        0,
        0,
        20 + udp,
        0,
        0,
        0,
        0,
        64,
        17,
        0,
        0,
        192,
        0,
        2,
        7,
        172,
        19,
        0,
        2,
    ];
    let sum: u32 = ip
        .chunks(2)
        .map(|b| u32::from(u16::from_be_bytes([b[0], b[1]])))
        .sum();
    let checksum = !(((sum & 0xffff) + (sum >> 16)) as u16);
    ip[10..12].copy_from_slice(&checksum.to_be_bytes());
    ip.extend([0x84, 0x13, 0, 53, 0, udp, 0, 0]);
    ip.extend(dns);
    tun.send(&ip).unwrap();
}

/// Whether honk asks `server` that question within `wait`; its own questions pass.
fn asked(server: &UdpSocket, wait: Duration) -> bool {
    server.set_read_timeout(Some(wait)).unwrap();
    let mut packet = [0; 1500];
    while let Ok(n) = server.recv(&mut packet) {
        if packet[..n].windows(QUESTION.len()).any(|w| w == QUESTION) {
            return true;
        }
    }
    false
}

/// A capture that asks one AAAA question; the caller's end of the tun.
fn capture(ipv6_off: bool) -> UnixDatagram {
    let (tun, peer) = UnixDatagram::pair().unwrap();
    tun.set_nonblocking(true).unwrap();
    peer.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
    let owners = Arc::new(|_, _, _| None);
    let started = engine::start_tunnel(tun.as_fd(), 1500, "", ipv6_off, Arc::new(Allow), owners);
    assert_eq!(started, None);
    ask(&peer);
    peer
}

#[test]
fn turning_ipv6_off_answers_aaaa_with_no_address() {
    let dir = TempDir::new("ipv6-off");
    let config = dir.path().join("initial.dae");
    let server = UdpSocket::bind("127.0.0.1:0").unwrap();
    let address = server.local_addr().unwrap();
    let data = dir.path().display();
    let seed = format!(
        r#"global {{
    nfqueue_enable: false
    data_dir: '{data}'
    tcp_check_url: 'http://127.0.0.1/ping'
    udp_check_dns: '127.0.0.1:53'
}}
dns {{
    upstream {{ server: 'udp://{address}' }}
    routing {{ request {{ fallback: server }} }}
}}
routing {{ fallback: direct }}
"#
    );
    std::fs::write(&config, seed).unwrap();
    assert_eq!(
        engine::open(Options {
            data_dir: dir.path().into(),
            crash_dir: dir.path().join("crash"),
            config,
            worker_threads: 2,
            hooks: Default::default(),
        }),
        None
    );

    let mut packet = [0; 1500];
    let peer = capture(true);
    let n = peer.recv(&mut packet).unwrap();
    let answer = &packet[28..n];
    assert_eq!(&answer[..2], b"\x12\x34");
    assert_eq!(answer[3] & 0xf, 0, "no error");
    assert_eq!(&answer[6..8], [0, 0], "no answer");
    assert!(!asked(&server, Duration::from_millis(200)));
    assert_eq!(engine::stop_tunnel().unwrap(), "standby");

    let _peer = capture(false);
    assert!(asked(&server, Duration::from_secs(3)));
    assert_eq!(engine::stop_tunnel().unwrap(), "standby");
}
