#!/bin/sh
# The negative control of tools/check-components.sh: the gate must pass a page that composes the library, fail on a
# planted violation of each rule, and fail when the allowlist is above or below what a file measures or grew since a
# base revision.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
page="$tmp/app/src/debug/kotlin/dev/doona/android/prototype/rv"
mkdir -p "$page"
none="$tmp/none.allow"
: > "$none"
gate() { # <allowlist> [gate arguments]
    gate_allow=$1
    shift
    COMPONENTS_ROOT=$tmp COMPONENTS_ALLOW=$gate_allow "$here/check-components.sh" "$@" 2>&1
}

cat > "$page/RvCleanPage.kt" <<'KT'
@Composable
internal fun RvCleanPage() {
    // Text(" a comment may name Text( and 16.dp")
    val note = """
        Text( and Icon( are examples
    """ // and a comment after the closing quotes: Text(" is no call")
    val sample = "Text( with ${format("Icon(")}"
    val index = 0 /* Text("comment") */
    RvText("clean", Rv.type.rowTitle, Modifier.padding(RvSpace.gutter).rvRowPress(Role.Button, {}))
}
KT
out=$(gate "$none") || { echo "FAIL: a clean page was refused: $out" >&2; exit 1; }
echo "ok: a clean page passes"

plant() { # <rule> <line>
    printf '@Composable\ninternal fun RvPlanted() {\n    %s\n}\n' "$2" > "$page/RvPlanted.kt"
    if out=$(gate "$none"); then echo "FAIL: a planted $1 violation passed: $2" >&2; exit 1; fi
    case $out in *"RvPlanted.kt: 1 $1 hit"*) echo "ok: a planted $1 violation fails" ;; *) echo "FAIL: $1 not named in: $out" >&2; exit 1 ;; esac
}
plant dp 'Box(Modifier.padding(13.dp))'
plant colour 'Box(Modifier.background(Color(0xFF123456)))'
plant colour 'Box(Modifier.background(Color.White))'
plant style 'RvText("x", TextStyle(fontSize = 15.sp))'
plant widget 'Text("a raw Text")'
plant widget 'Icon(painterResource(R.drawable.x), null)'
plant widget 'androidx.compose.material3.Text("a qualified raw Text")'
plant click 'Box(Modifier.clickable { })'
plant click 'Box(Modifier.selectable(true, onClick = { }))'
# A page-built add row (the 策略 page's 新增規則 before RvAddRow): the add glyph in the page's own disc or glyph.
plant add 'RvRow({ RvIconDisc(R.drawable.rv_sym_add) }, stringResource(R.string.rv_policy_new_rule), null, onClick = {}) { RvChevron() }'
plant add 'RvGlyph(R.drawable.rv_sym_add, RvSize.removeGlyph, Rv.colors.card)'
# An action row that borrows the add glyph (導入設定 before its own glyph).
plant add 'RvSettingsNavRow("import", R.drawable.rv_sym_add, {})'
# A popup menu's add item is the menu component: it passes.
printf '@Composable\ninternal fun RvPlanted() {\n    RvMenuItem("add", R.drawable.rv_sym_add, onClick = {})\n}\n' > "$page/RvPlanted.kt"
out=$(gate "$none") || { echo "FAIL: a menu item with the add glyph was refused: $out" >&2; exit 1; }
echo "ok: a menu item with the add glyph passes"
# A page-built switch or radio row (設定's and 依 App's rows before RvSwitchRow and RvRadioRow).
plant rowctl 'RvRow({ RvIconDisc(R.drawable.x) }, "t", null, Modifier.rvRowToggle(on, {}), endFirstLine = true) { RvSwitch(on) }'
plant rowctl 'RvRow({ RvIconDisc(R.drawable.x) }, "t", null, Modifier.rvRowSelect(on, {})) { RvRadio(on) }'
# A hand-built value and chevron (策略's ValueRow), with a blank line between the gap and the chevron.
plant navend "$(printf 'Row {\n        RvText(value, Rv.type.rowSub)\n        Spacer(Modifier.width(RvSpace.trailingGap))\n\n        RvChevron()\n    }')"
# A disc coloured per call: the delete disc in error on one page, in text on another.
plant tint 'RvIconDisc(R.drawable.rv_sym_delete, Rv.colors.error)'
plant tint 'RvIconDisc(R.drawable.rv_sym_delete, color = Rv.colors.error)'
# A `//` inside a string literal starts no comment, so what follows the string is still read.
plant widget 'val note = "see https://doona.dev // the site"; Text("a raw Text")'
plant widget 'val note = "example: ${Text("x")}"'
plant widget 'val note = """example: ${list.map { Text(it) }}"""'
plant widget 'val n = 1 /* " */
    Text("x")'
plant widget 'val index = 0 /* """ /* nested */
    */ Text("a raw Text")'
plant dp "val quote = '\"'; Box(Modifier.padding(13.dp))"
# A `"""` raw string runs over lines: its text may hold a `//`, and what follows its closing quotes is code again.
# (The gate once read each line alone: the `//` in the raw text hid the call after the closing quotes.)
plant widget "$(printf 'val note = """\n        see https://doona.dev"""; Text("a raw Text")')"
plant widget 'val say = """He said "hi" // and left"""; Text("a raw Text")'
rm "$page/RvPlanted.kt"

# A type named after a widget is a declaration, not a call; a call on the same page still fails.
printf 'internal sealed interface RvMark {\n    data class Icon(val glyph: Int) : RvMark\n}\n' > "$page/RvDeclared.kt"
out=$(gate "$none") || { echo "FAIL: a class named Icon was read as a call: $out" >&2; exit 1; }
echo "ok: a class named after a widget is no call"
plant widget 'Icon(painterResource(R.drawable.x), null)'
rm "$page/RvDeclared.kt" "$page/RvPlanted.kt"

(
    tmp="$tmp/main-only"
    page="$tmp/app/src/main/kotlin/dev/doona/android/feature/settings"
    mkdir -p "$page"
    plant widget 'Text("a feature page without RV imports")'
)

# An allowlist line: at its measure it passes, below the measure it fails (new hit), above it fails (stale).
printf '@Composable\ninternal fun RvTwo() {\n    Text("a")\n    Text("b")\n}\n' > "$page/RvTwo.kt"
f=debug/kotlin/dev/doona/android/prototype/rv/RvTwo.kt
printf '%s|widget|2|two raw texts for the control\n' "$f" > "$tmp/exact.allow"
printf '%s|widget|1|one only\n' "$f" > "$tmp/low.allow"
printf '%s|widget|3|three\n' "$f" > "$tmp/high.allow"
printf '%s|widget|2|\n' "$f" > "$tmp/noreason.allow"
gate "$tmp/exact.allow" > /dev/null || { echo "FAIL: an allowlist at the measure was refused" >&2; exit 1; }
echo "ok: an allowlist at the measure passes"
for a in low high noreason; do
    if gate "$tmp/$a.allow" > /dev/null; then echo "FAIL: the $a allowlist passed" >&2; exit 1; fi
    echo "ok: the $a allowlist fails"
done

# The allowlist only shrinks: against the one at a base revision, an added line or a raised count fails, a lowered one
# passes. The fixture tree is its own repository, with exact.allow committed as the base.
git -C "$tmp" init -q
cp "$tmp/exact.allow" "$tmp/base.allow"
git -C "$tmp" add base.allow
git -C "$tmp" -c user.name=gate -c user.email=gate@invalid -c commit.gpgsign=false commit -q -m base
ratchet() { cp "$tmp/$1.allow" "$tmp/base.allow"; gate "$tmp/base.allow" --base-rev HEAD; }
printf '%s|widget|2|two raw texts for the control\n%s|dp|1|a new exception\n' "$f" "$f" > "$tmp/added.allow"
printf '@Composable\ninternal fun RvTwo() {\n    Text("a")\n    Text("b")\n    Box(Modifier.padding(13.dp))\n}\n' > "$page/RvTwo.kt"
if out=$(ratchet added); then echo "FAIL: an allowlist line not in the base passed" >&2; exit 1; fi
case $out in *"added to the allowlist, not in HEAD"*) echo "ok: an added allowlist line fails" ;; *) echo "FAIL: added line not named in: $out" >&2; exit 1 ;; esac
printf '@Composable\ninternal fun RvTwo() {\n    Text("a")\n    Text("b")\n    Text("c")\n}\n' > "$page/RvTwo.kt"
printf '%s|widget|3|three raw texts\n' "$f" > "$tmp/raised.allow"
if out=$(ratchet raised); then echo "FAIL: a count raised over the base passed" >&2; exit 1; fi
case $out in *"raised from 2 in HEAD to 3"*) echo "ok: a raised count fails" ;; *) echo "FAIL: raised count not named in: $out" >&2; exit 1 ;; esac
printf '@Composable\ninternal fun RvTwo() {\n    Text("a")\n}\n' > "$page/RvTwo.kt"
printf '%s|widget|1|one raw text\n' "$f" > "$tmp/lowered.allow"
out=$(ratchet lowered) || { echo "FAIL: a lowered count was refused: $out" >&2; exit 1; }
echo "ok: a lowered count passes"
# A rule the base allowlist did not name (its `# rules:` line, or the first six without one) is a first freeze: its
# lines are not compared; once the base names it, an added line of it fails.
printf '@Composable\ninternal fun RvTwo() {\n    Text("a")\n    RvRadio(on)\n}\n' > "$page/RvTwo.kt"
printf '%s|widget|1|one raw text\n%s|rowctl|1|a new rule'"'"'s first freeze\n' "$f" "$f" > "$tmp/fresh.allow"
out=$(ratchet fresh) || { echo "FAIL: a new rule's first freeze was refused: $out" >&2; exit 1; }
echo "ok: a new rule's first freeze passes"
{ printf '# rules: dp colour style widget click add rowctl\n'; cat "$tmp/lowered.allow"; } > "$tmp/base.allow"
git -C "$tmp" add base.allow
git -C "$tmp" -c user.name=gate -c user.email=gate@invalid -c commit.gpgsign=false commit -q -m rules
{ printf '# rules: dp colour style widget click add rowctl\n'; cat "$tmp/fresh.allow"; } > "$tmp/named.allow"
if out=$(ratchet named); then echo "FAIL: an added line of a rule the base names passed" >&2; exit 1; fi
case $out in *"rowctl: added to the allowlist, not in HEAD"*) echo "ok: an added line of a named rule fails" ;; *) echo "FAIL: named rule not named in: $out" >&2; exit 1 ;; esac

"$here/check-components.sh" > /dev/null
echo "check-components negative control: the gate fails on each planted violation, passes a clean page, keeps the allowlist from growing, and the real tree passes"
