//! The events of a `text/event-stream` body as honk frames them: `event`, `id` and `data` lines
//! ending in LF, a blank line after each event, and `:` comments for its heartbeats.

/// One event: its id (the cursor to resume after), its name and its data.
#[derive(Debug, PartialEq, Eq)]
pub struct Event {
    pub id: Option<String>,
    pub event: String,
    pub data: String,
}

/// The bytes read so far that do not yet end an event.
#[derive(Default)]
pub(crate) struct Parser {
    pending: Vec<u8>,
}

impl Parser {
    pub(crate) fn push(&mut self, bytes: &[u8]) {
        self.pending.extend_from_slice(bytes);
    }

    /// How many bytes wait for the end of their event.
    pub(crate) fn pending(&self) -> usize {
        self.pending.len()
    }

    /// The next whole event, skipping blocks without data (comments, heartbeats).
    pub(crate) fn next_event(&mut self) -> Option<Event> {
        while let Some(end) = self.pending.windows(2).position(|w| w == b"\n\n") {
            let block: Vec<u8> = self.pending.drain(..end + 2).collect();
            if let Some(event) = parse(&String::from_utf8_lossy(&block[..end])) {
                return Some(event);
            }
        }
        None
    }
}

fn parse(block: &str) -> Option<Event> {
    let (mut id, mut event, mut data) = (None, None, Vec::new());
    for line in block.split('\n') {
        let (field, value) = line.split_once(':').unwrap_or((line, ""));
        let value = value.strip_prefix(' ').unwrap_or(value);
        match field {
            "id" => id = Some(value.to_owned()),
            "event" => event = Some(value.to_owned()),
            "data" => data.push(value),
            _ => {}
        }
    }
    (!data.is_empty()).then(|| Event {
        id,
        event: event.unwrap_or_else(|| "message".to_owned()),
        data: data.join("\n"),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn events_split_across_reads_skip_heartbeats() {
        let mut parser = Parser::default();
        parser.push(b": heartbeat\n\nevent: log\nid: c1\nda");
        assert_eq!(parser.next_event(), None);
        parser.push(b"ta: {\"a\":1}\n\ndata: x\ndata: y\n\n");
        assert_eq!(
            parser.next_event(),
            Some(Event {
                id: Some("c1".into()),
                event: "log".into(),
                data: "{\"a\":1}".into(),
            })
        );
        assert_eq!(
            parser.next_event(),
            Some(Event {
                id: None,
                event: "message".into(),
                data: "x\ny".into(),
            })
        );
        assert_eq!((parser.next_event(), parser.pending()), (None, 0));
    }
}
