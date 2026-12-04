"""只重建失效的资源单元，并保留完整产物目录。"""
from collections import defaultdict
from hashlib import sha256
import json
from pathlib import Path
import shutil
import sys
from tempfile import TemporaryDirectory


TOOLS = Path(__file__).resolve().parent
SOURCE = Path('src/main/resources')
DATA = Path('data/hk3gtl')
SCENE = Path('assets/hk3gtl/models/scene')
TEXTURES = Path('assets/hk3gtl/textures')
PATTERNS = DATA / 'catalog/multiblock_pattern_library.json'
CHAPTER = Path('assets/hk3gtl/ftbquests/chapters/hk3_multiblock_patterns.snbt')


def read(path):
    return json.loads(path.read_text('utf8'))


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf8')


class Units:
    def __init__(self, output, state, python, dependencies):
        self.output, self.state = output, state
        self.previous = read(state) if state.is_file() else {'files': {}, 'units': {}}
        self.files, self.units, self.rebuilt = {}, {}, []
        self.recipe = [python, *[self.digest(TOOLS / path) for path in [Path(__file__).name, *dependencies]]]
        output.mkdir(parents=True, exist_ok=True)

    def digest(self, path):
        name = path.as_posix()
        stat = path.stat()
        stamp = [stat.st_ino, stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns]
        saved = self.files.get(name) or self.previous['files'].get(name)
        if saved is None or saved[0] != stamp:
            digest = sha256()
            with path.open('rb') as stream:
                for block in iter(lambda: stream.read(1024 * 1024), b''):
                    digest.update(block)
            saved = [stamp, digest.hexdigest()]
        self.files[name] = saved
        return saved[1]

    def run(self, key, inputs, action, settings=()):
        fingerprint = [*self.recipe, *settings, {str(name): self.digest(path) for name, path in inputs.items()}]
        saved = self.previous['units'].get(key)
        if (saved and saved['input'] == fingerprint and
                all((self.output / name).is_file() and self.digest(self.output / name) == digest
                    for name, digest in saved['output'].items())):
            self.units[key] = saved
            return saved['result']
        with TemporaryDirectory(dir=self.output.parent) as temporary:
            root = Path(temporary)
            for name, source in inputs.items():
                target = root / name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(source, target)
            result = action(root)
            outputs = {}
            for path in sorted(root.rglob('*')):
                if path.is_file():
                    name = path.relative_to(root).as_posix()
                    target = self.output / name
                    digest = self.digest(path)
                    if not target.is_file() or self.digest(target) != digest:
                        target.parent.mkdir(parents=True, exist_ok=True)
                        path.replace(target)
                    outputs[name] = digest
                    self.files.pop(path.as_posix())
        self.units[key] = {'input': fingerprint, 'output': outputs, 'result': result}
        self.rebuilt.append(key)
        return result

    def finish(self):
        kept = {name for unit in self.units.values() for name in unit['output']}
        for path in self.output.rglob('*'):
            if path.is_file() and path.relative_to(self.output).as_posix() not in kept:
                path.unlink()
        write(self.state.with_suffix('.tmp'), {'units': self.units, 'files': self.files})
        self.state.with_suffix('.tmp').replace(self.state)
        print(f'{self.state.stem}：重建 {len(self.rebuilt)}，复用 {len(self.units) - len(self.rebuilt)}。', flush=True)
        if self.rebuilt and len(self.rebuilt) <= 20:
            print('  ' + ', '.join(self.rebuilt), flush=True)


def compact_stage(output, state, python, report):
    from structure_delivery import compact_runtime_structures as compact

    units = Units(output, state, python, ['structure_delivery/' + name for name in (
        'compact_runtime_structures.py', 'build_late_approved_resources_20261026.py', 'project_paths.py')])
    data = SOURCE / DATA
    keys = sorted(path.stem for path in (data / 'approved_architecture').glob('*.json'))
    records = []
    for key in keys:
        preview = data / 'structures/approved_preview' / (key + '.bin.gz')
        files = [data / 'approved_architecture' / (key + '.json'), data / 'structures/approved' / (key + '.json'),
                 preview if preview.is_file() else data / 'structures/approved' / (key + '.nbt')]
        records.append(units.run(key, {}, lambda root: compact.build(key, root / DATA),
                                 [units.digest(path) for path in files]))
    for path in sorted((data / 'structures/compact').glob('*.bin.gz')):
        key = path.name.removesuffix('.bin.gz')
        if key not in keys:
            units.run(key, {}, lambda root: compact.index_existing(path, root / DATA), [units.digest(path)])
    units.finish()
    write(report, dict(structures=records, total_blocks=sum(row['blocks'] for row in records),
                       total_bytes=sum(row['bytes'] for row in records)))


def selected(inventory, *roots):
    return {Path(name): root / name for root, names in zip(roots, read(inventory)) for name in names}


def runtime_stage(output, state, python, inventory, compact_root, xz):
    import compact_runtime_blueprints as blueprints
    import compact_runtime_scenes as scenes
    import compress_runtime_geometry as geometry
    import generate_multiblock_pattern_library as patterns
    import hollow_runtime_structures as hollow
    from structure_delivery.hollow_scene_resources import SCENES

    units = Units(output, state, python, ['compact_runtime_blueprints.py', 'compact_runtime_scenes.py',
        'compress_runtime_geometry.py', 'generate_multiblock_pattern_library.py', 'sanitize_release_resources.py',
        'hollow_runtime_structures.py', 'structure_delivery/hollow_blueprint.py',
        'structure_delivery/hollow_scene_resources.py'])
    files = selected(inventory, SOURCE, compact_root)
    files.pop(PATTERNS, None)
    files.pop(CHAPTER, None)
    structures = DATA / 'structures'
    fixed = {'w01_hall': 'w01', 'w02_19c_a2': 'w02', 'w03_c9': 'w03', 'hyperion_construction': 'hyperion'}
    fixed.update({f'w{i:02}_candidate': f'w{i:02}' for i in range(4, 16)})
    shapes, owners = {}, {}
    for path in files:
        name = path.name.removesuffix('.bin.gz')
        if path.parent == structures / 'compact' and path.name.endswith('.bin.gz'):
            shapes[name] = path, DATA / 'compact_architecture' / (name + '.json')
        elif path.parent == structures and name in fixed:
            shapes[fixed[name]] = path, None
    for key, (path, metadata) in shapes.items():
        owners[path] = key
        if metadata:
            owners[metadata] = owners[structures / 'jei_materials' / (key + '.txt')] = key
        if key in SCENES:
            name = SCENES[key]
            owners[structures / (name + '_mask.bin.gz')] = key
            owners.update({file: key for file in files if file.parent == SCENE and
                           file.name.startswith((name + '.', name + '_'))})
    nexus = structures / 'ae_nexus_a1.nbt'
    owners[nexus] = 'ae_nexus'
    groups = defaultdict(dict)
    for name, source in files.items():
        groups[owners.get(name, name.as_posix())][name] = source
    wonders = [list(entry) for entry in patterns.wonders()]
    controller = dict(wonders)['w01']

    def convert(root, key, inputs):
        result = {'blueprints': [], 'scenes': []}
        if key in shapes:
            path, metadata_path = shapes[key]
            path = root / path
            meta = root / metadata_path if metadata_path else None
            if hollow.read_header(path)['count'] >= hollow.THRESHOLD:
                result['hollow'] = hollow.process_structure((root, key, path, meta))
            if meta and meta.is_file():
                entry = read(meta)
                result['counts'] = patterns.blueprint_counts(path, entry['machine'], entry.get('layout_state_overrides'))
            elif not meta:
                result['counts'] = patterns.blueprint_counts(path, controller if key == 'w01' else None)
        if key == 'ae_nexus':
            result['counts'] = patterns.nbt_counts(root / nexus)
        for path in sorted(p for p in inputs if p.is_relative_to(structures) and p.name.endswith('.bin.gz')):
            item = blueprints.compact(root / path, root)
            if item:
                result['blueprints'].append(item)
        names = [name for name in scenes.SCENES if SCENE / (name + '.json.gz') in inputs]
        result['scenes'] = scenes.compact(root, None, names)
        if xz == 'true':
            geometry.main(root)
        return result

    records = {key: units.run(key, inputs, lambda root: convert(root, key, inputs),
                             [xz, controller if key == 'w01' else '']) for key, inputs in sorted(groups.items())}
    counts = {key: record['counts'] for key, record in records.items() if 'counts' in record}
    counts['network_injector'] = {}
    language = SOURCE / 'assets/hk3gtl/lang/zh_cn.json'

    metadata = sorted(output / path for path in files if path.parent == DATA / 'compact_architecture'
                      and path.suffix == '.json')

    def catalog(root):
        entries = patterns.entries(output, counts, language, metadata)
        patterns.write(root / PATTERNS, entries)
        patterns.write(root / CHAPTER, patterns.chapter(entries), indent=2)

    units.run('pattern-catalog', {}, catalog, [units.digest(language), wonders, counts,
              {path.relative_to(output).as_posix(): units.digest(path) for path in metadata}])
    units.finish()
    reports = state.parent
    hollowed = [record['hollow'] for record in records.values() if 'hollow' in record]
    write(reports / 'runtime-hollow-structures.json', dict(threshold=hollow.THRESHOLD, shell_thickness=hollow.THICKNESS,
        summary=dict(structures=len(hollowed), blocks_before=sum(row['before'] for row in hollowed),
                     blocks_after=sum(row['after'] for row in hollowed), removed=sum(row['removed'] for row in hollowed)),
        structures=hollowed))
    packed = [row for record in records.values() for row in record['blueprints']]
    write(reports / 'runtime-blueprints.json', dict(format='HK3Z/1', block_records=65536, resources=packed,
        source_bytes=sum(row['source_bytes'] for row in packed), runtime_bytes=sum(row['runtime_bytes'] for row in packed)))
    scenes.write_report(reports / 'runtime-scenes.json', [row for record in records.values() for row in record['scenes']])


def texture_stage(output, state, python, inventory, report):
    from optimize_runtime_textures import optimize

    units = Units(output, state, python, ['optimize_runtime_textures.py', 'sanitize_release_resources.py'])
    groups = defaultdict(dict)
    for name, source in selected(inventory, SOURCE).items():
        groups[name.as_posix().removesuffix('.mcmeta')][name] = source
    records = [row for key, files in sorted(groups.items()) for row in units.run(key, files, optimize)]
    units.finish()
    write(report, dict(item_frame_size=[64, 64], large_texture_size=[128, 128], textures=records,
        source_bytes=sum(row['source_bytes'] for row in records), runtime_bytes=sum(row['runtime_bytes'] for row in records)))


def public_stage(output, state, python, inventory, runtime, textures):
    from sanitize_release_resources import sanitize_file

    units = Units(output, state, python, ['sanitize_release_resources.py'])
    for name, source in sorted(selected(inventory, SOURCE, runtime, textures).items()):
        units.run(name.as_posix(), {name: source}, lambda root: sanitize_file(root / name, name, skip_textures=True))
    units.finish()


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf8')
    mode, output, state, python, *args = sys.argv[1:]
    {'compact': compact_stage, 'runtime': runtime_stage, 'textures': texture_stage, 'public': public_stage}[mode](
        Path(output), Path(state), python, *[arg if arg in ('true', 'false') else Path(arg) for arg in args])
