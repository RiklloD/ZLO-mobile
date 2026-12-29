"""Puts `carrier.blood` into the client in place of the three functions that make requests."""
import pathlib, re, sys
at = pathlib.Path(sys.argv[1])
def cut(name, heads):
    f = at / name
    lines = f.read_text().split("\n")
    for head in heads:
        i = next((n for n, l in enumerate(lines) if l.startswith(head)), None)
        if i is None: sys.exit(f"{name} has no `{head}` any more: look at over/client/carrier.blood")
        j = next(n for n in range(i, len(lines)) if lines[n] == "}")
        while i > 0 and lines[i - 1].startswith("///"): i -= 1
        del lines[i:j + 1]
    f.write_text("\n".join(lines))
cut("http.blood", ["priv fn exchange(", "pub fn Client.answered("])
cut("send.blood", ["pub fn send_once(", "pub fn send_file(", "pub fn send_chunk("])
# A phone sends its files with the words: it has no staged file to send in parts.
f = at / "uploads.blood"
t = f.read_text()
if "\npriv fn verify(" not in t: sys.exit("uploads.blood is written in another way")
f.write_text(t[:t.index("\npriv fn verify(")] + "\n")
f = at / "http.blood"
t = f.read_text()
if "pub bundle Wire = {\n" not in t: sys.exit("the client's Wire is written in another way")
f.write_text(t.replace("pub bundle Wire = {\n", "pub bundle Wire = {\n    Carrier,\n", 1))
f = at / "package.blood"
t = f.read_text()
if 'symbols: ["zlo_keychain_*"' not in t: sys.exit("the client's package names its symbols in another way")
f.write_text(t.replace('symbols: [', 'symbols: ["zlo_phone_*", ', 1))
