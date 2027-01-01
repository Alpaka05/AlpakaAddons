"""Builds src/main/resources/assets/alpaka/original_looks.tsv: what SkyBlock items looked like before
Hypixel's resource pack, for Cache Resource Pack's Original Textures.

With the pack, Hypixel turned about a thousand items into paper that only wears a model from the
pack, so the item the client gets no longer says what it used to be. The NotEnoughUpdates item
repository (MIT license) knew each one before that; its current files say paper as well, so this
walks each file's history back to the last version without a model from the pack.

Only items whose original differs from what Hypixel sends today are listed: a Hyperion is still an
iron sword underneath, which the mod sees for itself. Items that came out after the pack never had
another look and are left out; they keep the pack's.

One line per item, tab separated: SkyBlock id, the pack's model (without hypixel_skyblock:item/),
1.8 material, damage value, and the head's texture hash where there is one. The model finds items in
menus, which often carry no id.

Run: python3 tools/BuildOriginalLooks.py [folder of an existing clone]
"""
import base64
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.request

REPO = "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO"
HYPIXEL_ITEMS = "https://api.hypixel.net/v2/resources/skyblock/items"
# The pack came in June 2026; this far back every item is still what it was.
SINCE = "2026-03-01"
OUT = os.path.join(os.path.dirname(__file__), "..", "src/main/resources/assets/alpaka/original_looks.tsv")

PACK_MODEL = re.compile(r'ItemModel:\\?"hypixel_skyblock:([a-z0-9_./-]+)')
VANILLA_MODEL = re.compile(r'ItemModel:\\?"minecraft:([a-z0-9_]+)\\?"')
TEXTURE = re.compile(r'Value:\\?"([A-Za-z0-9+/=]+)\\?"')
SKIN_HASH = re.compile(r"textures\.minecraft\.net/texture/([0-9a-f]+)")


def git(repo, *args, stdin=None):
    return subprocess.run(["git", "-C", repo, *args], input=stdin, stdout=subprocess.PIPE, check=True).stdout


def versions(repo):
    """Every version of every item file, newest first: {path: [blob, ...]}."""
    found = {}
    log = git(repo, "log", "--first-parent", "-m", "--raw", "--no-abbrev", "--no-renames", "--format=", "--", "items/")
    for line in log.decode().splitlines():
        meta, path = line.split("\t", 1)
        old, new = meta.split()[2:4]
        blobs = found.setdefault(path, [])
        for blob in (new, old):
            if set(blob) != {"0"} and blob not in blobs:
                blobs.append(blob)
    return found


def read_blobs(repo, blobs):
    """The contents of the blobs, in one git process."""
    out = git(repo, "cat-file", "--batch", stdin="\n".join(blobs).encode() + b"\n")
    contents, at = {}, 0
    for blob in blobs:
        end = out.index(b"\n", at)
        size = int(out[at:end].split()[2])
        contents[blob] = out[end + 1:end + 1 + size]
        at = end + 1 + size + 1
    return contents


def look(item):
    """(material, damage, skin) of one item file, or None when it only knows the pack's model."""
    nbt = item.get("nbttag", "")
    material = item.get("itemid", "").removeprefix("minecraft:")
    damage = item.get("damage", 0)
    if not material or PACK_MODEL.search(nbt):
        return None
    if model := VANILLA_MODEL.search(nbt):
        material, damage = model.group(1), 0
    skin = ""
    if material in ("skull", "player_head"):
        material = "skull_item"
        if texture := TEXTURE.search(nbt):
            value = texture.group(1)
            decoded = base64.b64decode(value + "=" * (-len(value) % 4)).decode("utf-8", "replace")
            if found := SKIN_HASH.search(decoded):
                skin = found.group(1)
                # Newer files leave the damage value of a player head out.
                damage = 3
        if damage == 3 and not skin:
            return None
    return material, damage, skin


def modern(material):
    """Enough of today's names to see that GOLD_AXE and golden_axe are the same."""
    name = re.sub("^gold_", "golden_", re.sub("^wood_", "wooden_", material.lower()))
    return name.replace("_spade", "_shovel")


def main():
    if len(sys.argv) > 1:
        repo = sys.argv[1]
    else:
        repo = os.path.join(tempfile.mkdtemp(), "neu")
        subprocess.run(["git", "clone", "-q", "--bare", "--shallow-since=" + SINCE, REPO, repo], check=True)
    request = urllib.request.Request(HYPIXEL_ITEMS, headers={"User-Agent": "Mozilla/5.0"})
    hypixel = {i["id"]: i for i in json.load(urllib.request.urlopen(request))["items"]}

    history = versions(repo)
    contents = read_blobs(repo, sorted({blob for blobs in history.values() for blob in blobs}))
    lines, never = [], []
    for path, blobs in sorted(history.items()):
        item_id = os.path.basename(path).removesuffix(".json")
        parsed = []
        for blob in blobs:
            try:
                parsed.append(json.loads(contents[blob]))
            except ValueError:
                pass
        known = hypixel.get(item_id, {})
        models = [known.get("item_model", "").removeprefix("hypixel_skyblock:")] \
            if known.get("item_model", "").startswith("hypixel_skyblock:") else []
        models += [m.group(1) for p in parsed if (m := PACK_MODEL.search(p.get("nbttag", "")))]
        # Pets, runes and shards are filed as NAME;LEVEL, which is no SkyBlock id; they are heads anyway.
        if not models or ";" in item_id:
            continue
        original = next((l for l in map(look, parsed) if l), None)
        if original is None or original[0] == "paper":
            if known.get("material") == "PAPER":
                never.append(item_id)
            continue
        if modern(known.get("material", "")) == modern(original[0]) and not original[2] \
                and known.get("durability", 0) == original[1]:
            continue
        lines.append("\t".join((item_id, models[0].removeprefix("item/"), original[0], str(original[1]), original[2])).rstrip())
    with open(OUT, "w", encoding="utf-8", newline="\n") as out:
        out.write("\n".join(lines) + "\n")
    print(f"{len(lines)} items written, {len(never)} paper items without an original: {never[:20]}")


if __name__ == "__main__":
    main()
