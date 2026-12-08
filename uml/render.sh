#!/usr/bin/env bash
# Рендерит все PlantUML-диаграммы папки uml в PNG и SVG (раскладка — Graphviz).
#
# Перед рендером к строкам внутри блоков классов добавляются неразрывные отступы:
# PlantUML рисует поля вплотную к рамке, а отступы делают подписи читаемыми.
# Использование: bash render.sh <путь к plantuml.jar> <каталог uml>
set -euo pipefail
JAR="$1"
DIR="$(cd "$2" && pwd)"
export GRAPHVIZ_DOT="${GRAPHVIZ_DOT:-/opt/homebrew/bin/dot}"
WORK="$(mktemp -d)"
mkdir -p "$DIR/png" "$DIR/svg"

python3 -I - "$DIR" "$WORK" <<'EOF'
import glob, os, re, sys
src_dir, work = sys.argv[1], sys.argv[2]
NB = "\u00a0"
opener = re.compile(r"^\s*(?:class|interface|object|enum|abstract)\b.*\{\s*$")
for path in sorted(glob.glob(os.path.join(src_dir, "*.puml"))):
    lines = open(path, encoding="utf-8").read().split("\n")
    out, depth, body = [], 0, []
    def flush():
        for ln in body:
            out.append(NB + ln.strip() + NB + NB)
        body.clear()
    for ln in lines:
        if depth > 0:
            if ln.strip() == "}":
                flush()
                out.append(ln)
                depth -= 1
                continue
            if ln.strip() == "" or ln.strip().startswith(("'", "..", "==")):
                flush()
                out.append(ln)
            else:
                body.append(ln)
            continue
        out.append(ln)
        if opener.match(ln):
            depth = 1
    flush()
    name = os.path.basename(path)
    open(os.path.join(work, name), "w", encoding="utf-8").write("\n".join(out))
EOF

cd "$WORK"
java -Djava.awt.headless=true -jar "$JAR" -charset UTF-8 -tpng -o "$DIR/png" ./*.puml
java -Djava.awt.headless=true -jar "$JAR" -charset UTF-8 -tsvg -o "$DIR/svg" ./*.puml
rm -rf "$WORK"
for f in "$DIR"/png/*.png; do
  python3 -I - "$f" <<'EOF'
import struct, sys
p = sys.argv[1]
with open(p, "rb") as fh:
    head = fh.read(24)
w, h = struct.unpack(">II", head[16:24])
print("%-34s %5d x %5d px" % (p, w, h))
EOF
done
