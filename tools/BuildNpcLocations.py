"""Builds src/main/resources/assets/alpaka/minimap/npcs.json, the NPCs on the Island Map.

The places come from SkyHanni's data repository (hannibal002/SkyHanni-REPO, MIT License, see
minimap/npcs-license.txt): its island graphs tag the spots where an NPC stands. They are packed
into the mod, so the game asks nobody for them. Run this again to pick up new or moved NPCs:

    python3 tools/BuildNpcLocations.py [folder with the island graphs, instead of downloading them]
"""
import json
import os
import sys
import urllib.request

BASE = "https://raw.githubusercontent.com/hannibal002/SkyHanni-REPO/main/"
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

# The same NPC tagged twice this close together (a spot on either side of a counter) is one.
SAME = 6


def fetch(path):
    with urllib.request.urlopen(BASE + path, timeout=60) as answer:
        return answer.read().decode("utf-8")


def graph(name):
    if len(sys.argv) > 1:
        with open(os.path.join(sys.argv[1], name + ".json"), encoding="utf-8") as file:
            return json.load(file)
    return json.loads(fetch(f"constants/island_graphs/{name}.json"))


def main():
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
    lines = []
    for island, npcs in islands.items():
        npcs.sort()
        rows = ",\n".join("    " + json.dumps(npc, ensure_ascii=False) for npc in npcs)
        lines.append(f"  {json.dumps(island)}: [\n{rows}\n  ]")
        print(f"{island}: {len(npcs)}")
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, "npcs.json"), "w", encoding="utf-8", newline="\n") as file:
        file.write("{\n" + ",\n".join(lines) + "\n}\n")
    with open(os.path.join(OUT, "npcs-license.txt"), "w", encoding="utf-8", newline="\n") as file:
        file.write("npcs.json is built from the island graphs of https://github.com/hannibal002/SkyHanni-REPO\n"
                   "by tools/BuildNpcLocations.py. Their license:\n\n" + fetch("LICENSE"))


if __name__ == "__main__":
    main()
