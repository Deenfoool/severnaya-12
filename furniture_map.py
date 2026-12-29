"""Bind the interactive furniture in the authored V44 level and build the probe map."""

import copy
import gzip
import json
import math
import struct
import uuid
from collections import Counter
from pathlib import Path


WORKSPACE = Path(__file__).resolve().parent
SOURCE = WORKSPACE / "run/levels/Severnaya-12.bdengine"
OUTPUT = WORKSPACE / "probe/levels/Severnaya-12.bdengine"
MANIFEST = "custom-models/manifest.json"

# These are authored furniture actuators. Appliance controls, seats, plumbing
# and building doors have their own interactions and remain separate.
MOTORS = set("""
anim_bc2bae048abb4e anim_679e8ce15c6b45 anim_1ffb6237cbb24e anim_8f61f4d04fd04f anim_d054b85743fc42
anim_503b3ec6fc524f anim_d2f42c6ba2de46 anim_3fca1f44967447 anim_b754f7eeb6dc43
anim_6107d65602ce40 anim_59faef8ad1b64b anim_b68af810d0e34c anim_2fe1d8f9ee2a49
anim_538f37243d3a42 anim_212ca3a67ab248
kitchen_028 kitchen_029 kitchen_030 kitchen_031 kitchen_032 kitchen_033 kitchen_041 kitchen_042 kitchen_043
kitchen_059 kitchen_060 kitchen_061 kitchen_062 kitchen_077 kitchen_078 kitchen_079 kitchen_080
kitchen_127 kitchen_128 kitchen_147 kitchen_148
hall_016 hall_017 hall_037 hall_040 hall_049 hall_050 hall_051 hall_068 hall_069 hall_070
obs_003 obs_004 obs_005 obs_019 obs_020 obs_021 obs_022 obs_023 obs_024 obs_080 obs_081
obs_098 obs_099 obs_114 obs_115 obs_135 obs_136 obs_137 obs_150
radio35_008 radio35_009 radio35_010 radio35_011 radio35_012 radio35_013 radio35_041 radio35_042 radio35_043
detail37_003 detail37_004 detail37_005 detail37_006 detail37_007 detail37_008 detail37_017
anim_861977152c634c anim_eba8c4504f244e anim_5a4c3ebc11f14c anim_29637664ef0949 anim_96729165c56742
anim_465a0a64ed5c43 anim_c8f2bbb860f64d anim_29001bcc338045 anim_0458cd64a38a43 anim_5487f923bdf64b
anim_0d6f7acf6c5540 anim_d8f830618a8643 anim_4d5d1eff0c8c42 anim_ae8bb6fdd70f41
""".split())

# Model displays restrict the desk interaction to the actual table, excluding
# nearby documents, lamps and scenery grouped with it in the editor.
DESKS = {
    "s12_motion_0116": ("lounge", "Журнальный столик"),
    "s12_motion_0395": ("laundry", "Рабочий стол прачечной"),
    "s12_dining_106": ("dining", "Обеденный стол"),
    "s12_obs_076": ("recorders", "Стол самописцев"),
    "s12_obs_096": ("chart", "Картографический стол"),
    "s12_radio35_139": ("dispatch", "Стол радиорубки"),
    "s12_out34_070": ("field", "Полевой стол"),
}

BENCH = "s12_gen36_111"
BENCH_PARTS = (range(9, 13), range(13, 17), range(17, 21))


def encode_json(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


def read_archive(path):
    payload = gzip.decompress(path.read_bytes())
    if not payload.startswith(b"PRJ2"):
        raise ValueError(f"{path} is not a PRJ2 project")
    count, = struct.unpack_from("<I", payload, 5)
    files = {}
    offset = 9
    for _ in range(count):
        name_length, = struct.unpack_from("<H", payload, offset)
        offset += 2
        name = payload[offset:offset + name_length].decode("utf-8")
        offset += name_length
        data_length, = struct.unpack_from("<I", payload, offset)
        offset += 4
        if name in files or offset + data_length > len(payload):
            raise ValueError(f"Invalid PRJ2 entry {name}")
        files[name] = payload[offset:offset + data_length]
        offset += data_length
    if offset != len(payload):
        raise ValueError("Trailing PRJ2 data")
    return payload[:5], files


def write_archive(path, header, files):
    payload = bytearray(header + struct.pack("<I", len(files)))
    for name, data in files.items():
        name = name.encode("utf-8")
        payload.extend(struct.pack("<H", len(name)) + name + struct.pack("<I", len(data)) + data)
    temp = path.with_suffix(".tmp")
    temp.write_bytes(gzip.compress(payload, compresslevel=3, mtime=0))
    temp.replace(path)


def item_slug(node):
    name = node.get("defaultItemState", {}).get("name", "")
    return name.removeprefix("custom:") if name.startswith("custom:") else ""


def furniture_id(key):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f"severnaya-12/v44/furniture/{key}"))


def collection(key, label, action, children, **properties):
    return {
        "isCollection": True,
        "name": label,
        "uuid": furniture_id(key),
        "children": children,
        "customProperties": dict(type="furniture", action=action, id=key, **properties),
    }


def bind_motor(node, properties):
    if properties["type"] == "drawer" or properties["mode"] == "translate":
        action, amount = "slide", properties["travel"]
    elif properties["mode"] == "rotate":
        action, amount = "hinge", properties["angleDeg"]
    else:
        raise ValueError(f"Unexpected motion for {properties['id']}")
    if properties["axis"] not in ("x", "y", "z") or not math.isfinite(float(amount)) or not float(amount):
        raise ValueError(f"Invalid motion for {properties['id']}")
    properties.update(type="furniture", action=action, amount=amount)
    for axis in "XYZ":
        properties.setdefault(f"origin{axis}", "0")


def split_bench(node, files, manifest):
    asset = next(asset for asset in manifest["assets"] if asset["slug"] == BENCH)
    model = json.loads(files[asset["modelPath"]])
    original = model["elements"]
    if len(original) != 23 or [part["name"] for part in original[9:21]] != [f"Part {i}" for i in range(10, 22)]:
        raise ValueError("The V44 toolboxes no longer match their source model")
    boxes = []
    for index, parts in enumerate(BENCH_PARTS, start=1):
        key = f"generator_toolbox_{index}"
        slug = f"{BENCH}_toolbox_{index}"
        clone = copy.deepcopy(asset)
        clone.update(id=f"custom_model_{slug}", name=slug, slug=slug,
                     modelFileName=f"{slug}.json", modelPath=f"custom-models/{slug}/{slug}.json")
        texture = clone["textures"][0]
        texture_path = texture["path"]
        texture.update(id=f"texture_{slug}", name=f"{slug}.png",
                       path=f"custom-models/{slug}/textures/0_{slug}.png")
        files[texture["path"]] = files[texture_path]
        files[clone["modelPath"]] = encode_json({
            **model, "textures": {"base": f"minecraft:{slug}"}, "elements": [original[i] for i in parts],
        })
        manifest["assets"].append(clone)

        display = copy.deepcopy(node)
        display.update(uuid=furniture_id(f"{key}/display"), name=f"custom:{slug}[display=none]",
                       objectName=f"Ящик с инструментом {index}")
        for state in ("itemState", "defaultItemState"):
            display[state]["name"] = f"custom:{slug}"
        boxes.append(collection(key, f"Ящик с инструментом {index}", "slide", [display],
                                axis="z", amount="-0.34", collision="dynamic"))
    detached = {index for parts in BENCH_PARTS for index in parts}
    model["elements"] = [part for index, part in enumerate(original) if index not in detached]
    files[asset["modelPath"]] = encode_json(model)
    return boxes


def apply(root, files, manifest):
    seen_motors = set()
    seen_desks = set()
    bench_count = 0

    def visit(node):
        nonlocal bench_count
        properties = node.get("customProperties", {})
        if node.get("isCollection") and isinstance(properties, dict):
            node_id = properties.get("id")
            if properties.get("type") == "drawer" or node_id in MOTORS:
                bind_motor(node, properties)
                if node_id in seen_motors:
                    raise ValueError(f"Repeated actuator {node_id}")
                seen_motors.add(node_id)
        if "children" not in node:
            return

        children = []
        for child in node["children"]:
            visit(child)
            slug = item_slug(child)
            if slug in DESKS:
                if slug in seen_desks:
                    raise ValueError(f"Repeated desk asset {slug}")
                seen_desks.add(slug)
                key, label = DESKS[slug]
                children.append(collection(f"desk_{key}", label, "desk", [child]))
            elif slug == BENCH:
                bench_count += 1
                children.append(child)
                children.extend(split_bench(child, files, manifest))
            else:
                children.append(child)
        node["children"] = children

    visit(root)
    if MOTORS - seen_motors or set(DESKS) - seen_desks or bench_count != 1:
        raise ValueError(f"Unexpected V44 furniture inventory: {MOTORS - seen_motors}, {set(DESKS) - seen_desks}, {bench_count}")


def bindings(node):
    properties = node.get("customProperties", {})
    if isinstance(properties, dict) and properties.get("type") == "furniture":
        assert node["isCollection"] and node["children"]
        yield properties
    for child in node.get("children", ()):
        yield from bindings(child)


def main():
    header, files = read_archive(SOURCE)
    roots = json.loads(files["scene.json"])
    manifest = json.loads(files[MANIFEST])
    apply(roots[0], files, manifest)
    furniture = list(bindings(roots[0]))
    ids = {binding["id"] for binding in furniture}
    if len(ids) != len(furniture):
        raise ValueError("Repeated furniture id")
    files["scene.json"] = encode_json(roots)
    files[MANIFEST] = encode_json(manifest)
    write_archive(OUTPUT, header, files)
    print(dict(Counter(binding["action"] for binding in furniture)))


if __name__ == "__main__":
    main()
