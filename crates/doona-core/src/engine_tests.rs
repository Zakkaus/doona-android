use super::*;
use crate::testutil::TempDir;
use std::io::{Read, Write};
use std::net::UdpSocket;
use std::os::fd::AsFd;
use std::os::unix::net::UnixStream;
use std::sync::mpsc;
use std::time::Duration;

struct Allow;
impl SocketProtector for Allow {
    fn protect(&self, _: RawFd) -> io::Result<()> {
        Ok(())
    }
}

// A single IPv4/UDP fixture, not a TUN driver. IPv4 permits a zero UDP checksum.
fn packet(port: u16) -> [u8; 32] {
    let mut ip = [
        0x45, 0, 0, 32, 0, 1, 0, 0, 64, 17, 0x39, 0xc4, 192, 0, 2, 7, 127, 0, 0, 1, 0x84, 0x13, 0,
        0, 0, 12, 0, 0, b'p', b'i', b'n', b'g',
    ];
    ip[22..24].copy_from_slice(&port.to_be_bytes());
    ip
}

fn exchange(peer: &mut UnixStream) {
    let echo = UdpSocket::bind("127.0.0.1:0").unwrap();
    echo.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
    peer.write_all(&packet(echo.local_addr().unwrap().port()))
        .unwrap();
    let mut buf = [0; 1500];
    let (n, source) = echo.recv_from(&mut buf).unwrap();
    assert_eq!(&buf[..n], b"ping");
    echo.send_to(b"pong", source).unwrap();
    let n = peer.read(&mut buf).unwrap();
    assert!(buf[..n].ends_with(b"pong"));
}

#[test]
fn failed_usage_flush_keeps_a_stopped_tunnel() {
    let dir = TempDir::new("failed-flush");
    let config = dir.path().join("initial.dae");
    std::fs::write(&config, format!("global {{\n nfqueue_enable: false\n dial_mode: ip\n data_dir: '{}'\n}}\nrouting {{ fallback: direct }}\n", dir.path().display())).unwrap();
    assert_eq!(
        open(Options {
            data_dir: dir.path().into(),
            crash_dir: dir.path().join("crash"),
            config,
            worker_threads: 2,
            hooks: Default::default()
        }),
        None
    );
    let (tun, mut peer) = UnixStream::pair().unwrap();
    peer.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
    let (looked_up, lookups) = mpsc::channel();
    let owners: UidResolver = Arc::new(move |protocol, local, _| {
        looked_up.send((protocol, local)).ok()?;
        Some(10123)
    });
    assert_eq!(
        start_tunnel(tun.as_fd(), 1500, "", Arc::new(Allow), owners),
        None
    );
    let runtime = &ENGINE.get().unwrap().runtime;
    runtime
        .handle()
        .block_on(runtime.engine().sample_usage_now())
        .unwrap();
    exchange(&mut peer);
    let lookup = lookups.recv_timeout(Duration::from_secs(3)).unwrap();
    assert_eq!(lookup, (17, "192.0.2.7:33811".parse().unwrap()));
    runtime
        .handle()
        .block_on(runtime.engine().sample_usage_now())
        .unwrap();
    let db = rusqlite::Connection::open(dir.path().join("state/honk.db")).unwrap();
    db.execute_batch("CREATE TRIGGER refuse_usage BEFORE INSERT ON traffic_usage_hourly BEGIN SELECT RAISE(ABORT, 'usage flush refused'); END").unwrap();
    drop(peer);
    let event: serde_json::Value = serde_json::from_str(&await_tunnel_failure(0).unwrap()).unwrap();
    assert_eq!(event["epoch"], 1);
    assert_eq!(stop_tunnel().unwrap(), "standby");
    // The stop dropped the lookup, and with it the sender.
    lookups.try_iter().for_each(drop);
    assert_eq!(
        lookups.recv_timeout(Duration::ZERO),
        Err(mpsc::RecvTimeoutError::Disconnected)
    );
}
