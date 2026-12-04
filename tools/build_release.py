"""从独立的增量工作区生成并核验完整发布 JAR。"""
import argparse
from datetime import datetime, timezone
from hashlib import sha256
import json
import msvcrt
import os
from pathlib import Path
import re
import shutil
import subprocess
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
BLUEPRINT_MANIFEST = 'source_archives/approved_architecture/manifest.json'
INPUT_DIRS = ('src', 'tools', 'source_archives', 'libs', 'gradle', 'kubejs')
INPUT_FILES = ('.gitattributes', '.gitignore', 'CREDITS.txt', 'LICENSE.txt', 'build.gradle',
               'settings.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat', 'package.json',
               'package-lock.json', 'generator-voltage-tier-builds.mjs', 'build_block_ids.json',
               'catalog_nodes.json', 'gtl_voltage_tier_analysis.json', 'structure_catalog.json', 'gtlcore.mixin.json')


def fingerprint(path):
    with path.open('rb') as stream:
        digest = sha256()
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
        return {'size': stream.tell(), 'sha256': digest.hexdigest()}


def scan(root, cache):
    paths = [root / name for name in INPUT_FILES if (root / name).is_file()]
    paths.extend(path for name in INPUT_DIRS for path in (root / name).rglob('*')
                 if path.is_file() and '__pycache__' not in path.parts and path.suffix != '.pyc')
    current = {}
    for path in sorted(paths):
        name = path.relative_to(root).as_posix()
        stat = path.stat()
        signature = [stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns]
        saved = cache.get(name)
        current[name] = saved if saved and saved[0] == signature else [signature, fingerprint(path)]
    cache.clear()
    cache.update(current)
    return {name: record for name, (_, record) in current.items()}


def changes(before, after):
    return {key: sorted(names) for key, names in (
        ('added', after.keys() - before.keys()), ('removed', before.keys() - after.keys()),
        ('modified', (key for key in before.keys() & after.keys() if before[key] != after[key])))}


def save(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def snapshot(source, index):
    shared_cache, source_cache = index
    for _ in range(3):
        try:
            wanted = scan(ROOT, shared_cache)
            previous = scan(source, source_cache)
            restored = {}
            if BLUEPRINT_MANIFEST in wanted:
                entries = json.loads((ROOT / BLUEPRINT_MANIFEST).read_text('utf-8'))['files']
                restored = {item['path']: previous[item['path']] for item in entries
                            if item['path'] not in wanted and previous.get(item['path']) ==
                            {'size': item['bytes'], 'sha256': item['sha256']}}
            expected = wanted | restored
            diff = changes(previous, expected)
            for name in diff['removed']:
                (source / name).unlink()
            for name in diff['added'] + diff['modified']:
                target = source / name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(ROOT / name, target)
            if expected == scan(source, source_cache) and wanted == scan(ROOT, shared_cache):
                return wanted
        except FileNotFoundError:
            continue
    raise SystemExit('构建输入仍在变化，未能取得一致的快照。')


def verify(artifact, version):
    with ZipFile(artifact) as jar:
        mod = jar.read('META-INF/mods.toml').decode('utf-8').split('[[mods]]', 1)[1].split('[[', 1)[0]
        fields = dict(re.findall(r'^\s*(modId|version)\s*=\s*"([^"]+)"', mod, re.M))
        if fields != {'modId': 'hk3gtl', 'version': version}:
            raise SystemExit(f'JAR 元数据不匹配：{fields}')
        mixin = json.loads(jar.read('hk3gtl.mixins.json'))
        json.loads(jar.read(mixin['refmap']))
        package = mixin['package'].replace('.', '/')
        mixin_names = [name for group in ('mixins', 'client', 'server') for name in mixin.get(group, ())]
        for name in mixin_names:
            jar.getinfo(f'{package}/{name.replace(".", "/")}.class')
        for resource in ('assets/hk3gtl/lang/zh_cn.json', 'data/hk3gtl/catalog/multiblock_pattern_library.json',
                         'assets/hk3gtl/ftbquests/chapters/hk3_multiblock_patterns.snbt',
                         'data/hk3gtl/research/research_execution.json'):
            jar.getinfo(resource)
        for resource in ('data/hk3gtl/structures/compact/i43.bin',
                         'assets/hk3gtl/models/scene/w10_a3.scene.bin'):
            if not any(resource + suffix in jar.namelist() for suffix in ('.gz', '.xz')):
                raise SystemExit(f'JAR 缺少几何资源：{resource}')
        return len(mixin_names)


def build(args, work):
    source = work / 'source'
    stamp = datetime.now(timezone.utc).strftime('%Y%m%d-%H%M%S-%fZ')
    log = ROOT / 'logs' / f'hk3gtl-{args.version}-{args.lane}-{stamp}'
    log.mkdir(parents=True)
    print('核对并同步构建输入……', flush=True)
    index_file = work / 'input-index.json'
    index = json.loads(index_file.read_text('utf-8')) if index_file.is_file() else [{}, {}]
    files = snapshot(source, index)
    temporary_index = index_file.with_suffix('.tmp')
    save(temporary_index, index)
    temporary_index.replace(index_file)
    manifest = log / 'input-snapshot.json'
    save(manifest, {'snapshot_time_utc': datetime.now(timezone.utc).isoformat(), 'files': files})
    command = ['cmd.exe', '/d', '/c', 'gradlew.bat', '--offline', '--build-cache', '--console=plain',
               '--max-workers=4', '--project-cache-dir', str(work / 'project-cache'),
               f'-Pmod_version={args.version}', '-Parchives_base_name=hk3gtl', '-Phk3XzGeometry=true',
               'remapJar', '-x', 'check', '-x', 'test']
    env = dict(os.environ, PYTHONIOENCODING='utf-8')
    jdk = Path(os.environ.get('ProgramFiles', 'C:/Program Files')) / 'Java/jdk-21'
    if jdk.is_dir() and not env.get('JAVA_HOME'):
        env['JAVA_HOME'] = str(jdk)
    save(log / 'build-command.json', {'cwd': str(source), 'command': command, 'java_home': env.get('JAVA_HOME')})
    build_log = log / 'build.log'
    print(f'开始增量构建：{build_log}', flush=True)
    with build_log.open('wb') as output:
        result = subprocess.run(command, cwd=source, env=env, stdout=output, stderr=subprocess.STDOUT)
    if result.returncode:
        raise SystemExit(f'Gradle 退出码 {result.returncode}，见 {build_log}')
    artifact = source / 'build' / 'libs' / f'hk3gtl-{args.version}.jar'
    mixins = verify(artifact, args.version)
    expected = fingerprint(artifact)
    late = changes(files, scan(ROOT, index[0]))
    destination = ROOT / 'deliveries' / f'HK3GTL-{args.version}_{args.lane}_{stamp}'
    destination.mkdir(parents=True)
    jar = destination / f'{args.jar_name or "HK3GTL-" + args.version}.jar'
    shutil.copyfile(artifact, jar)
    if fingerprint(jar) != expected:
        raise SystemExit('交付副本的 SHA-256 与重映射产物不一致。')
    outcomes = dict(re.findall(r'^> Task (:\S+)(?: +([A-Z-]+))?\r?$', build_log.read_text('utf-8', errors='replace'), re.M))
    save(log / 'delivery.json', {'version': args.version, 'lane': args.lane, 'inputs': str(manifest),
        'input_manifest_sha256': fingerprint(manifest)['sha256'], 'changes_after_snapshot': late,
        'build_log': str(build_log), 'tasks': {name: state or 'EXECUTED' for name, state in outcomes.items()},
        'artifact': str(artifact), 'jar': str(jar), 'mixin_classes_checked': mixins, **expected})
    print(jar, expected['sha256'], sep='\n', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('version')
    parser.add_argument('--lane', default='0000')
    parser.add_argument('--jar-name', help='交付文件名，不含 .jar')
    args = parser.parse_args()
    if not re.fullmatch(r'[0-9]+(?:\.[0-9]+)+(?:-[a-zA-Z0-9.-]+)?', args.version) or not re.fullmatch(r'[0-9]{4}', args.lane):
        parser.error('请提供实际版本号和四位对话编号。')
    if args.jar_name and (Path(args.jar_name).name != args.jar_name or re.search(r'[<>:"/\\|?*]', args.jar_name)):
        parser.error('交付文件名不得包含路径或文件名保留字符。')
    work = ROOT / '.gradle-release-workspaces' / args.lane
    work.mkdir(parents=True, exist_ok=True)
    with (work / 'build.lock').open('a+b') as lock:
        lock.seek(0)
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        build(args, work)


if __name__ == '__main__':
    main()
