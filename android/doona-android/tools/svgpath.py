"""Strict SVG path data parsing, shared by the drawable generators; each writes the numbers its own way."""

import re

NUMBER = re.compile(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")
ARITY = {"m": 2, "l": 2, "h": 1, "v": 1, "c": 6, "s": 4, "q": 4, "t": 2, "a": 7, "z": 0}
COMMAND = re.compile(r"[\s,]*([A-Za-z])")
VALUE = re.compile(r"[\s,]*(" + NUMBER.pattern + ")")
FLAG = re.compile(r"[\s,]*([01])")


def parse(d, where):
    """Returns [(command, [numbers of one repetition, ...])], every number as written; an arc flag is one 0 or 1."""
    commands, position = [], 0

    def fail(problem):
        raise ValueError("%s: %s at %d: %r" % (where, problem, position, d[position : position + 20]))

    while match := COMMAND.match(d, position):
        command = match.group(1)
        arity = ARITY.get(command.lower())
        if arity is None:
            fail("path command %r" % command)
        position = match.end()
        groups = []
        while arity:
            group = []
            for index in range(arity):
                found = (FLAG if command in "Aa" and index in (3, 4) else VALUE).match(d, position)
                if not found:
                    break
                group.append(found.group(1))
                position = found.end()
            if len(group) != arity:
                if group:
                    fail("path data ends inside a %r" % command)
                break
            groups.append(group)
        if arity and not groups:
            fail("%r without numbers" % command)
        commands.append((command, groups))
    if d[position:].strip():
        fail("path data not understood")
    return commands
