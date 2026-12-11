#!/bin/bash
# Sets your new app's name, package and default accent. Run it once, right after cloning:
#
#   ./rename.sh "My App" com.mycompany.myapp [Accent]
#
# Accent is optional: Teal (default), Indigo, Purple, Sky, Green, Orange, Rose or Copper.
set -e
cd "$(dirname "$0")"

NAME="$1"; PACKAGE="$2"; ACCENT="${3:-}"
if [ -z "$NAME" ] || [ -z "$PACKAGE" ]; then
  echo "Usage: ./rename.sh \"My App\" com.mycompany.myapp [Accent]"; exit 1
fi
if ! [[ "$PACKAGE" =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ ]]; then
  echo "Package must look like com.mycompany.myapp (lowercase letters, digits, underscores, dots)."; exit 1
fi
if [ -n "$ACCENT" ] && ! grep -q "^    $ACCENT(\"" shared/src/commonMain/kotlin/com/example/starter/theme/AccentColor.kt; then
  echo "Unknown accent '$ACCENT'. Pick one of the names in theme/AccentColor.kt."; exit 1
fi
if grep -rq "com.example.starter" --include=*.kt shared/src/commonMain 2>/dev/null; then :; else
  echo "This project looks already renamed."; exit 1
fi

SLUG=$(echo "$NAME" | tr '[:upper:]' '[:lower:]' | sed -E 's/[^a-z0-9]+/-/g; s/^-+|-+$//g')
OLD_PKG="com.example.starter"
OLD_PATH="com/example/starter"
NEW_PATH="${PACKAGE//.//}"
NAME_ESC=$(printf '%s' "$NAME" | sed 's/[&/\\]/\\&/g')

# 1. Text replacements (package, app name, project name)
find . -type f \( -name "*.kt" -o -name "*.kts" -o -name "*.xml" -o -name "*.md" -o -name "*.properties" -o -name "*.toml" \) \
  -not -path "./.git/*" -not -path "*/build/*" -not -path "./.gradle/*" -not -name "STYLE_GUIDE.md" -not -name "README.md" -print0 |
  while IFS= read -r -d '' f; do
    perl -pi -e "s/\Q$OLD_PKG\E/$PACKAGE/g; s/Starter App/$NAME_ESC/g; s/\"starter-app\"/\"$SLUG\"/g" "$f"
  done

# 2. Move the source folders to the new package path
find . -type d -path "*/kotlin/$OLD_PATH" -not -path "*/build/*" | while read -r dir; do
  base="${dir%/$OLD_PATH}"
  mkdir -p "$base/$NEW_PATH"
  cp -R "$dir"/. "$base/$NEW_PATH"/
  rm -rf "$dir"
  find "$base" -type d -empty -delete 2>/dev/null || true
  mkdir -p "$base/$NEW_PATH"
done

# 3. Default accent
if [ -n "$ACCENT" ]; then
  perl -pi -e "s/val DEFAULT_ACCENT = AccentColor\.\w+/val DEFAULT_ACCENT = AccentColor.$ACCENT/" \
    "shared/src/commonMain/kotlin/$NEW_PATH/data/Settings.kt"
fi

# 4. Check nothing still uses the old package (including the Ionicons in ionicons/)
LEFT=$(grep -rlF "$OLD_PKG" --include=*.kt --include=*.kts --include=*.xml . \
  --exclude-dir=build --exclude-dir=.git --exclude-dir=.gradle 2>/dev/null || true)
if [ -n "$LEFT" ]; then
  echo "These files still contain $OLD_PKG:"; echo "$LEFT"; exit 1
fi

echo "Done: \"$NAME\" ($PACKAGE)${ACCENT:+, accent $ACCENT}. Build with ./gradlew :app:assembleDebug"
echo "Tip: the launcher icon is app/src/main/res/drawable/ic_launcher_foreground.xml and the icon color is in res/values/colors.xml."
echo "Icons: Ionicons in ionicons/; to remake them run claude/ionicons_update/tools/make_icons.sh code from the app folder."
