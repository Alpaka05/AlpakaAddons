"""Builds the NPCs on the Island Map in src/main/resources/assets/alpaka/minimap:
npcs.json (where each one stands and which head it has) and npc-heads.png (the heads).

The places come from SkyHanni's data repository (hannibal002/SkyHanni-REPO, MIT License): its
island graphs tag the spots where an NPC stands. Which skin an NPC wears comes from the item list of
NotEnoughUpdates (NotEnoughUpdates/NotEnoughUpdates-REPO, MIT License), the skin itself from
Minecraft's own texture server, and the faces of villagers and other mobs from the game's jar. See
minimap/npcs-license.txt. Everything is packed into the mod, so the game asks nobody for it. Run this
again to pick up new or moved NPCs:

    uv run --with pillow tools/BuildNpcLocations.py <NotEnoughUpdates-REPO folder> <minecraft-client.jar>
        [folder with the island graphs, instead of downloading them]
"""
import base64
import glob
import io
import json
import os
import re
import sys
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor

from PIL import Image

BASE = "https://raw.githubusercontent.com/hannibal002/SkyHanni-REPO/main/"
SKIN = "https://textures.minecraft.net/texture/"
OUT = os.path.join(os.path.dirname(__file__), "..", "src/main/resources/assets/alpaka/minimap")

# Island graph -> the island as the tab list names it (Islands.KNOWN). The Glacite Tunnels are part
# of the Dwarven Mines: the same world, further down.
ISLANDS = [
    ("HUB", "Hub"),
    ("THE_FARMING_ISLANDS", "The Farming Islands"),
    ("THE_PARK", "The Park"),
    ("GALATEA", "Moonglade Marsh"),
    ("TORRHUS_CANYON", "Torrhus Canyon"),
    ("SPIDER_DEN", "Spider's Den"),
    ("THE_END", "The End"),
    ("CRIMSON_ISLE", "Crimson Isle"),
    ("GOLD_MINES", "Gold Mine"),
    ("DEEP_CAVERNS", "Deep Caverns"),
    ("DWARVEN_MINES", "Dwarven Mines"),
    ("GLACITE_TUNNELS", "Dwarven Mines"),
    ("CRYSTAL_HOLLOWS", "Crystal Hollows"),
    ("BACKWATER_BAYOU", "Backwater Bayou"),
    ("LOTUS_ATOLL", "Lotus Atoll"),
    ("WINTER", "Jerry's Workshop"),
    ("DUNGEON_HUB", "Dungeon Hub"),
    ("THE_RIFT", "The Rift"),
    ("SAFARI", "Critter Safari"),
]

# How NotEnoughUpdates names the islands.
NEU_ISLANDS = {
    "hub": "Hub", "farming_1": "The Farming Islands", "foraging_1": "The Park", "foraging_2": "Moonglade Marsh",
    "foraging_3": "Torrhus Canyon", "combat_1": "Spider's Den", "combat_3": "The End", "crimson_isle": "Crimson Isle",
    "mining_1": "Gold Mine", "mining_2": "Deep Caverns", "mining_3": "Dwarven Mines",
    "crystal_hollows": "Crystal Hollows", "fishing_1": "Backwater Bayou", "lotus_atoll": "Lotus Atoll",
    "winter": "Jerry's Workshop", "dungeon_hub": "Dungeon Hub", "rift": "The Rift", "safari": "Critter Safari",
}

# Skins of NPCs NotEnoughUpdates has none for.
EXTRA = {
    "Auction Agent": "18614241b980319c02f5ee3ae1a7fc7ebf8b3fdd5301ed3d4e2159a80dae1d2c",
    "Auction Master": "31971d796dc4dc9af38cc97067963de4ed2bf999224257416dfb841488fd9e0d",
    "Banker": "3f1e8f9f5cea7baf56d9e0791057a7b23e79356e7683ed3f4760eaa6fc5dc4b1",
    "Bazaar": "c232e3820897429157619b0ee099fec0628f602fff12b695de54aef11d923ad7",
    "Captain Baha": "371c44ad407c021737ad78907b5068d7bcc0c658b2a2fbabf01706563bd9447d",
    "Coach Jackrabbit": "bc0cc67e79c228e541e68aeb1d81ed7af51166622ad4db9417d7a29d1b89af95",
    "Kelly": "6eb3f9e2ac0dd5f974e0ae710ee74f1d8e96e866a530b0f4b4177b9e635f34d7",
    "Romeo & Juliette": "621aabed3ba8b88b8de343b267bc49b2df0468c0ba4f20feb9852b74c22f3020",
    "Worker Xavier": "d20913d84bbf14c7c6c70204ff684980178f59859d5dbe6804e5c90de64c7642",
}

# NPCs that are mobs: the parts of the game's texture that make up the face, each a box in the
# texture and where it goes on the 8x8 head. A nose or snout is a box of its own on the model.
MOBS = {
    "villager": ("villager/villager", [((8, 10, 16, 18), (0, 0)), ((26, 2, 28, 5), (3, 5))]),
    "wandering_trader": ("wandering_trader/wandering_trader", [((8, 10, 16, 18), (0, 0)), ((26, 2, 28, 5), (3, 5))]),
    "witch": ("witch/witch", [((8, 10, 16, 18), (0, 0)), ((26, 2, 28, 5), (3, 5))]),
    "piglin": ("piglin/piglin", [((9, 8, 17, 16), (0, 0)), ((32, 2, 36, 6), (2, 4))]),
    "piglin_brute": ("piglin/piglin_brute", [((9, 8, 17, 16), (0, 0)), ((32, 2, 36, 6), (2, 4))]),
    "cow": ("cow/cow_temperate", [((6, 6, 14, 14), (0, 0)), ((2, 34, 8, 37), (1, 5))]),
    "snow_golem": ("snow_golem/snow_golem", [((8, 8, 16, 16), (0, 0))]),
    "zombie": ("zombie/zombie", [((8, 8, 16, 16), (0, 0))]),
    # A frog's head is flat and its eyes sit on top: its back, eyes and throat, put together.
    "frog": ("frog/frog_temperate", [((9, 13, 16, 21), (0, 0)), ((9, 13, 16, 21), (1, 0)), ((26, 5, 34, 8), (0, 5)),
                                     ((2, 9, 5, 10), (0, 2)), ((4, 4, 7, 5), (5, 2))]),
}
# A cat's head is no 8x8 face either: the one of the skin Mojang made of it.
MOB_SKINS = {"cat": "MHF_Ocelot"}
# The numbers of the old spawn eggs.
EGGS = {66: "witch", 92: "cow", 97: "snow_golem", 120: "villager"}

# The head of an NPC no list knows the skin of.
UNKNOWN = "villager"

# NPCs that stand next to one of another name and are not that one.
ALONE = {"Dr. Edwin", "Ramero", "Seskel"}

# The same NPC tagged twice this close together (a spot on either side of a counter) is one.
SAME = 6
# An NPC the two lists name differently but place this close together is the same one.
NEAR = 3

COLUMNS = 16


def get(url):
    with urllib.request.urlopen(url, timeout=60) as answer:
        return answer.read()


def graph(name):
    if len(sys.argv) > 3:
        with open(os.path.join(sys.argv[3], name + ".json"), encoding="utf-8") as file:
            return json.load(file)
    return json.loads(get(f"{BASE}constants/island_graphs/{name}.json"))


def places():
    islands = {}
    for name, island in ISLANDS:
        npcs = islands.setdefault(island, [])
        for node in graph(name).values():
            if "npc" not in node.get("Tags", []) or not node.get("Name"):
                continue
            x, y, z = (round(float(part)) for part in node["Position"].split(":"))
            title = node["Name"].strip()
            if any(n == title and abs(x - a) + abs(y - b) + abs(z - c) <= SAME for n, a, b, c in npcs):
                continue
            npcs.append((title, x, y, z))
    for npcs in islands.values():
        npcs.sort()
    return islands


def plain(name):
    """A name without what is in brackets behind it, its case and its punctuation."""
    return re.sub("[^a-z0-9]", "", re.sub(r"\([^)]*\)", "", name).lower())


def skins(folder):
    """What NotEnoughUpdates knows: (plain name, island, x, y, z, skin hash or mob)."""
    found = []
    for path in sorted(glob.glob(os.path.join(folder, "items", "*_NPC*.json"))):
        with open(path, encoding="utf-8") as file:
            item = json.load(file)
        nbt = item["nbttag"]
        value = re.search(r'Value:\\?"([A-Za-z0-9+/=]+)', nbt)
        model = re.search(r'ItemModel:\\?"minecraft:(\w+?)(?:_spawn_egg|_head)\\?"', nbt)
        if value:
            head = re.search(r"texture/([0-9a-f]+)", base64.b64decode(value[1] + "==").decode("utf-8", "ignore"))[1]
        elif model:
            head = model[1]
        elif item["itemid"] == "minecraft:spawn_egg":
            head = EGGS[item["damage"]]
        else:
            continue
        found.append((plain(re.sub("§.", "", item["displayname"])), NEU_ISLANDS.get(item.get("island")),
                      item.get("x"), item.get("y"), item.get("z"), head))
    return found


def head_of(npc, island, known):
    name, x, y, z = npc

    def away(entry):
        return abs(entry[2] - x) + abs(entry[3] - y) + abs(entry[4] - z) if entry[2] is not None else 1 << 20

    here = [entry for entry in known if entry[1] == island]
    named = [entry for entry in here if entry[0] == plain(name)]
    if named:
        return min(named, key=away)[5]
    if name in EXTRA:
        return EXTRA[name]
    named = [entry for entry in known if entry[0] == plain(name)]
    if named:
        return named[0][5]
    near = min(here, key=away, default=None)
    if near and away(near) <= NEAR and name not in ALONE:
        print(f"  {island}: {name} looks like {near[0]}, {away(near)} blocks away")
        return near[5]
    print(f"  {island}: no head for {name} at {x} {y} {z}")
    return None


def face_of_skin(data):
    """The front of the head with the layer over it."""
    skin = Image.open(io.BytesIO(data)).convert("RGBA")
    face = skin.crop((8, 8, 16, 16))
    # A skin with a filled second layer and no transparency at all has none: the game ignores it too.
    layer = skin.crop((40, 8, 48, 16))
    if skin.crop((32, 0, 64, 16)).getextrema()[3][0] < 255:
        face.alpha_composite(layer)
    face.putalpha(255)
    return face


def face_of_mob(jar, mob):
    if mob in MOB_SKINS:
        profile = json.loads(get("https://api.mojang.com/users/profiles/minecraft/" + MOB_SKINS[mob]))
        profile = json.loads(get("https://sessionserver.mojang.com/session/minecraft/profile/" + profile["id"]))
        textures = json.loads(base64.b64decode(profile["properties"][0]["value"]))
        return face_of_skin(get(textures["textures"]["SKIN"]["url"].replace("http:", "https:")))
    texture, parts = MOBS[mob]
    with jar.open(f"assets/minecraft/textures/entity/{texture}.png") as file:
        image = Image.open(io.BytesIO(file.read())).convert("RGBA")
    face = Image.new("RGBA", (8, 8), (0, 0, 0, 255))
    for box, at in parts:
        face.alpha_composite(image.crop(box), at)
    return face


def main():
    neu, jar = sys.argv[1], zipfile.ZipFile(sys.argv[2])
    islands = places()
    known = skins(neu)
    heads = {island: [head_of(npc, island, known) for npc in npcs] for island, npcs in islands.items()}

    # Every head once, the one for unknown NPCs first.
    wanted = sorted({head for row in heads.values() for head in row if head and head != UNKNOWN})
    with ThreadPoolExecutor(6) as pool:
        faces = list(pool.map(lambda head: face_of_skin(get(SKIN + head)) if len(head) > 20 else face_of_mob(jar, head), wanted))
    unique, index = {face_of_mob(jar, UNKNOWN).tobytes(): 0}, {None: 0, UNKNOWN: 0}
    for head, face in zip(wanted, faces):
        index[head] = unique.setdefault(face.tobytes(), len(unique))
    rows = -(-len(unique) // COLUMNS)
    atlas = Image.new("RGBA", (COLUMNS * 8, rows * 8))
    for pixels, at in unique.items():
        atlas.paste(Image.frombytes("RGBA", (8, 8), pixels), (at % COLUMNS * 8, at // COLUMNS * 8))

    lines = []
    for island, npcs in islands.items():
        entries = ",\n".join("    " + json.dumps([*npc, index[head]], ensure_ascii=False)
                             for npc, head in zip(npcs, heads[island]))
        lines.append(f"  {json.dumps(island)}: [\n{entries}\n  ]")
        print(f"{island}: {len(npcs)}")
    os.makedirs(OUT, exist_ok=True)
    atlas.save(os.path.join(OUT, "npc-heads.png"), optimize=True)
    with open(os.path.join(OUT, "npcs.json"), "w", encoding="utf-8", newline="\n") as file:
        file.write("{\n" + ",\n".join(lines) + "\n}\n")
    with open(os.path.join(neu, "LICENSE"), encoding="utf-8") as file:
        neu_license = file.read()
    with open(os.path.join(OUT, "npcs-license.txt"), "w", encoding="utf-8", newline="\n") as file:
        file.write("npcs.json and npc-heads.png are made by tools/BuildNpcLocations.py.\n\n"
                   "The places are from the island graphs of https://github.com/hannibal002/SkyHanni-REPO.\n"
                   "Their license:\n\n" + get(BASE + "LICENSE").decode("utf-8").strip() + "\n\n\n"
                   "Which skin an NPC wears is from the item list of\n"
                   "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO. Its license:\n\n"
                   + neu_license.strip() + "\n\n\n"
                   "The heads are cut from the skins of Hypixel's NPCs and from Minecraft's own textures.\n")
    print(f"{sum(map(len, islands.values()))} NPCs, {len(unique)} heads, "
          f"{sum(head is None for row in heads.values() for head in row)} without one")


if __name__ == "__main__":
    main()
