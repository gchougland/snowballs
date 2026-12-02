"""Check Snowballs JSON, schema structure, and references against installed assets.

Uses the local Hytale schema when available, with the standard-library schema
subset needed by these assets. The server remains authoritative for codecs and
registered custom interaction types. No game files are modified or extracted.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import sys
import zipfile


ROOT = Path(__file__).resolve().parents[1]
RESOURCES = ROOT / "src/main/resources"
DEFAULT_ASSETS = Path(os.environ.get("APPDATA", "")) / "Hytale/install/pre-release/package/game/latest/Assets.zip"
DEFAULT_SCHEMAS = ROOT.parent / "HytaleSourceCode/hytale-shared-source/HytaleAssets/Schema"
SCHEMA_TYPES = (
    ("Server/Item/Items/", "Item.json"),
    ("Server/Item/RootInteractions/", "RootInteraction.json"),
    ("Server/Item/Block/Hitboxes/", "BlockBoundingBoxes.json"),
    ("Server/Item/Animations/", "ItemPlayerAnimations.json"),
    ("Server/Models/", "ModelAsset.json"),
    ("Server/ProjectileConfigs/", "ProjectileConfig.json"),
    ("Server/Audio/SoundEvents/", "SoundEvent.json"),
    ("Server/Entity/Trails/", "Trail.json"),
    ("Server/Entity/Effects/", "EntityEffect.json"),
)
FILE_FIELDS = {"Model", "Texture", "CustomModel", "TexturePath", "Icon", "Animation", "FirstPerson", "ThirdPerson", "ThirdPersonMoving", "ThirdPersonFace"}
ID_FIELDS = {"SystemId", "SpawnerId", "TrailId", "PlayerAnimationsId", "ItemPlayerAnimationsId", "LocalSoundEventId", "WorldSoundEventId", "SoundEventId", "BlockSoundSetId", "BlockParticleSetId", "ItemSoundSetId", "HitboxType", "EntityEffectId", "EffectId", "Config", "PhysicalMaterialId"}


class SchemaCheck:
    def __init__(self, directory: Path):
        self.directory = directory
        self.cache: dict[str, dict] = {}

    def load(self, filename: str):
        if filename not in self.cache:
            self.cache[filename] = json.loads((self.directory / filename).read_text(encoding="utf-8-sig"))
        return self.cache[filename]

    def check(self, value, schema, filename, at="$", depth=0):
        if depth > 150 or schema is True:
            return []
        if schema is False:
            return [f"{at}: disallowed value"]
        if not isinstance(schema, dict):
            return []
        # Custom server codecs extend the installed Interaction discriminator.
        if isinstance(value, dict) and str(value.get("Type", "")).startswith("Snowballs_"):
            return []
        if "$ref" in schema:
            ref_file, _, pointer = schema["$ref"].partition("#")
            ref_file = ref_file or filename
            target = self.load(ref_file)
            for key in pointer.lstrip("/").split("/") if pointer else []:
                target = target[key.replace("~1", "/").replace("~0", "~")]
            return self.check(value, target, ref_file, at, depth + 1)
        for alternatives in ("anyOf", "oneOf"):
            if alternatives in schema:
                attempts = [self.check(value, s, filename, at, depth + 1) for s in schema[alternatives]]
                if not any(not a for a in attempts):
                    return min(attempts, key=len)
        errors = []
        for part in schema.get("allOf", []):
            errors += self.check(value, part, filename, at, depth + 1)
        types = schema.get("type", [])
        types = [types] if isinstance(types, str) else types
        matches = {
            "null": value is None,
            "boolean": isinstance(value, bool),
            "integer": isinstance(value, int) and not isinstance(value, bool),
            "number": isinstance(value, (int, float)) and not isinstance(value, bool),
            "string": isinstance(value, str),
            "object": isinstance(value, dict),
            "array": isinstance(value, list),
        }
        if types and not any(matches.get(t, True) for t in types):
            return [f"{at}: expected {'/'.join(types)}, got {type(value).__name__}"]
        if "enum" in schema and value not in schema["enum"]:
            errors.append(f"{at}: {value!r} is outside allowed enum")
        if isinstance(value, str) and "pattern" in schema and not re.search(schema["pattern"], value):
            errors.append(f"{at}: value does not match {schema['pattern']}")
        if isinstance(value, (int, float)) and not isinstance(value, bool):
            if value < schema.get("minimum", float("-inf")):
                errors.append(f"{at}: below minimum")
            if value > schema.get("maximum", float("inf")):
                errors.append(f"{at}: above maximum")
        if isinstance(value, dict):
            properties = schema.get("properties", {})
            for key in schema.get("required", []):
                if key not in value:
                    errors.append(f"{at}: missing {key}")
            for key, child in value.items():
                if key in properties:
                    errors += self.check(child, properties[key], filename, at + "." + key, depth + 1)
                else:
                    pattern_schema = next((v for k, v in schema.get("patternProperties", {}).items() if re.search(k, key)), None)
                    additional = pattern_schema if pattern_schema is not None else schema.get("additionalProperties", True)
                    errors += self.check(child, additional, filename, at + "." + key, depth + 1)
        elif isinstance(value, list) and isinstance(schema.get("items"), dict):
            for index, child in enumerate(value):
                errors += self.check(child, schema["items"], filename, f"{at}[{index}]", depth + 1)
        return errors


def walk(value, visit, at="$"):
    if isinstance(value, dict):
        for key, child in value.items():
            visit(key, child, at + "." + key)
            walk(child, visit, at + "." + key)
    elif isinstance(value, list):
        for i, child in enumerate(value):
            walk(child, visit, f"{at}[{i}]")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, default=DEFAULT_ASSETS)
    parser.add_argument("--schemas", type=Path, default=DEFAULT_SCHEMAS)
    args = parser.parse_args()
    if not args.assets.is_file():
        parser.error(f"Assets.zip not found: {args.assets}")
    with zipfile.ZipFile(args.assets) as archive:
        available = set(archive.namelist())
    local_files = list(RESOURCES.rglob("*"))
    available.update(p.relative_to(RESOURCES).as_posix() for p in local_files if p.is_file())
    asset_ids = {Path(p).stem for p in available if p.startswith("Server/")}
    schemas = SchemaCheck(args.schemas) if args.schemas.is_dir() else None
    errors = []
    count = checked_schemas = 0
    for path in local_files:
        if path.suffix not in {".json", ".particlesystem", ".particlespawner", ".blockymodel", ".blockyanim"} or path.name == "manifest.json":
            continue
        relative = path.relative_to(RESOURCES).as_posix()
        try:
            data = json.loads(path.read_text(encoding="utf-8-sig"))
        except (ValueError, UnicodeError) as e:
            errors.append(f"{relative}: invalid JSON: {e}")
            continue
        count += 1
        schema_file = "ParticleSpawner.json" if path.suffix == ".particlespawner" else "ParticleSystem.json" if path.suffix == ".particlesystem" else next((schema for prefix, schema in SCHEMA_TYPES if relative.startswith(prefix)), None)
        if schemas and schema_file and (args.schemas / schema_file).exists():
            errors.extend(f"{relative}: {e}" for e in schemas.check(data, schemas.load(schema_file), schema_file))
            checked_schemas += 1

        def reference(key, value, at):
            if key in FILE_FIELDS and isinstance(value, str) and "/" in value:
                if "Common/" + value not in available:
                    errors.append(f"{relative}{at}: missing Common/{value}")
            if key in ID_FIELDS and isinstance(value, str) and value and value not in asset_ids:
                errors.append(f"{relative}{at}: missing asset ID {value}")
            if key == "Model" and isinstance(value, str) and "/" not in value and value not in asset_ids:
                errors.append(f"{relative}{at}: missing model ID {value}")
            if key == "Files" and isinstance(value, list):
                for sound in value:
                    if isinstance(sound, str) and "Common/" + sound not in available:
                        errors.append(f"{relative}{at}: missing sound {sound}")

        walk(data, reference)
    for error in errors:
        print(error, file=sys.stderr)
    print(f"Validated {count} JSON assets, {checked_schemas} schema structures, and Common/server references; {len(errors)} errors.")
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
