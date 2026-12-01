import os, glob, re

files = []
for d in ["docs/handover", "handover"]:
    for p in glob.glob(os.path.join(d, "*.md")):
        if os.path.basename(p) == "MASTER-PROMPT.md":
            continue
        files.append(p)

files.sort(key=lambda p: os.path.basename(p))

out = []
out.append("# CartelTV - Consolidated Handover Notes\n\n")
out.append(
    "> Auto-merged from per-session handover notes. Individual note files removed after merge.\n"
)
out.append(
    "> Last merged: 2026-11-30. Append new entries to this file; do not recreate per-session notes.\n\n"
)
out.append("## Table of contents\n\n")
for p in files:
    name = os.path.basename(p)
    anchor = re.sub(r"[^a-z0-9-]", "-", name.lower()).strip("-")
    out.append("- [{}]({})\n".format(name, "#" + anchor))
out.append("\n---\n\n")

for p in files:
    name = os.path.basename(p)
    anchor = re.sub(r"[^a-z0-9-]", "-", name.lower()).strip("-")
    with open(p, encoding="utf-8") as f:
        content = f.read().rstrip() + "\n"
    out.append('<a id="{}"></a>\n'.format(anchor))
    out.append("## {}\n\n".format(name))
    out.append("_Source: `{}`_\n\n".format(p))
    out.append(content)
    out.append("\n---\n\n")

with open("docs/handover/CONSOLIDATED.md", "w", encoding="utf-8") as f:
    f.write("".join(out))

print("merged {} files -> docs/handover/CONSOLIDATED.md".format(len(files)))
