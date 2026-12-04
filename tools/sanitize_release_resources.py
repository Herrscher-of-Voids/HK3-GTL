import json
from pathlib import Path
import struct
import sys


STRUCTURE_FIELDS = set('key machine controller size size_xyz'.split())
COMPACT_FIELDS = STRUCTURE_FIELDS | set('target_voltage blocks ports material_counts layout_state_overrides layout_records_sha256 compact_records_sha256 compact_sha256 source_architecture_sha256 runtime_format'.split())
ART_REPORTS = 'circuit_art75 electronic_art74 gt_circuit_assets voltage_art108 electronic_components voltage_casings voltage_palette circuit_series'.split()


def without(value, fields):
    if isinstance(value, dict):
        return {key: without(item, fields) for key, item in value.items()
                if key not in fields and not key.endswith('_quote') and not key.startswith('_comment')}
    if isinstance(value, list):
        return [without(item, fields) for item in value]
    return value


def select(value, fields):
    return {key: item for key, item in value.items() if key in fields}


def transform(path, project):
    value = json.loads(path.read_bytes())
    public = project(value)
    if public != value:
        path.write_text(json.dumps(public, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')


def strip_image_history(path):
    original = path.read_bytes()
    if b'XML:com.adobe.xmp\0' not in original:
        return
    chunks = [original[:8]]
    offset = 8
    while offset < len(original):
        length, kind = struct.unpack_from('>I4s', original, offset)
        end = offset + length + 12
        if kind != b'iTXt' or not original.startswith(b'XML:com.adobe.xmp\0', offset + 8):
            chunks.append(original[offset:end])
        offset = end
    public = b''.join(chunks)
    if public != original:
        path.write_bytes(public)


DATA = Path('data/hk3gtl')
ASSETS = Path('assets/hk3gtl')
TEXTURES = ASSETS / 'textures'
STRIPPED_FIELDS = {
    DATA / 'research/approved_industrial_processes.json': {'source'},
    DATA / 'research/industrial_processes.json': {'balance_note'},
    DATA / 'research/research_execution.json': {'structure_approval'},
    ASSETS / 'models/scene/cocoon_review.json': {'_history', 'runtime_provenance', 'description'},
    ASSETS / 'narrative/approved.json': {'source'},
}


def sanitize_file(path, name, skip_textures=False):
    if name.is_relative_to(TEXTURES) and skip_textures:
        return
    if name.parent == DATA / 'catalog' and name.suffix == '.json' and name.stem in ART_REPORTS:
        path.unlink()
    elif name == DATA / 'catalog/world_bubble_resources.json':
        transform(path, lambda value: select(value,
            {'schema', 'profile', 'version', 'sampling', 'roots', 'processed', 'remaining', 'catalog_hash'}))
    elif name.suffix == '.json' and name.parent in (DATA / 'structures/approved', DATA / 'compact_architecture'):
        fields = COMPACT_FIELDS if name.parent.name == 'compact_architecture' else STRUCTURE_FIELDS
        transform(path, lambda value: select(value, fields))
    elif name in STRIPPED_FIELDS:
        transform(path, lambda value: without(value, STRIPPED_FIELDS[name]))
    elif ((name.suffix == '.json' and any(name.is_relative_to(directory) for directory in
            (ASSETS / 'models', Path('data/forge/tags'), Path('data/gtceu/tags')))) or
            (name.is_relative_to(TEXTURES) and name.suffix == '.mcmeta')):
        transform(path, lambda value: without(value, {'_history'}))
    elif name.suffix == '.png' and name.is_relative_to(ASSETS):
        strip_image_history(path)


def sanitize(root, skip_textures=False):
    for path in root.rglob('*'):
        if path.is_file():
            sanitize_file(path, path.relative_to(root), skip_textures)


if __name__ == '__main__':
    sanitize(Path(sys.argv[1]), "--skip-textures" in sys.argv[2:])
