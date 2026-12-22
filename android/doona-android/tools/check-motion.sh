#!/bin/sh
# Fails when Kotlin outside the design system (designsystem/) defines a transition of its own. Every scene type has one
# motion, named in RvMotion and played by a design-system component or by the page transitions in app/RvTransitions.kt;
# a page, a feature or a sheet asks for the component and never writes the spec.
#
# Forbidden outside designsystem/, app/RvTransitions.kt, app/RvHost.kt and the sample host prototype/rv/RvHost.kt:
# a transitionSpec of any kind, slideIn/slideOut/scaleIn/scaleOut, EnterTransition, ExitTransition, ContentTransform,
# AnimatedContent, NavDisplay, and a bare tween/spring/keyframes (a duration that is not read through the RvMotionScale
# as `motion.tween(RvMotion.X)`). A line that must stay carries `// motion: <reason>`.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
[ -d "$root/app/src" ] || { echo "check-motion: missing input $root/app/src" >&2; exit 1; }
pattern='[Tt]ransitionSpec|\b(slideIn|slideOut|scaleIn|scaleOut)[A-Za-z]*\(|\b(EnterTransition|ExitTransition|ContentTransform)\b|\bAnimatedContent\(|\bNavDisplay\(|(^|[^A-Za-z_.])(tween|spring|keyframes)(<[^>]*>)?\('
hits=$(
    grep -rnE "$pattern" --include='*.kt' "$root/app/src" 2>/dev/null \
        | grep -vE '/designsystem/|/app/RvTransitions\.kt:|/app/RvHost\.kt:|/prototype/rv/RvHost\.kt:|/generated/' \
        | grep -vE '^[^:]+:[0-9]+:[[:space:]]*(//|\*|/\*)' \
        | grep -vE '// motion: [^ ]' || true
)
if [ -n "$hits" ]; then
    printf 'transition spec outside the design system (name the scene type in RvMotion instead):\n%s\n' "$hits" >&2
    exit 1
fi
echo "check-motion: no transition spec outside designsystem, app/RvTransitions.kt and the hosts"
