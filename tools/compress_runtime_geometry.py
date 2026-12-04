from concurrent.futures import ThreadPoolExecutor
import gzip
import lzma
from pathlib import Path
from shutil import copyfileobj
import sys


def compress(job):
    path, before = job
    target = path.with_suffix('.xz')
    with gzip.open(path, 'rb') as source, lzma.open(target, 'wb', preset=6) as output:
        copyfileobj(source, output, 1024 * 1024)
    after = target.stat().st_size
    if after < before:
        path.unlink()
        return target, before, after
    target.unlink()


def jobs(root):
    patterns = ('assets/hk3gtl/models/scene/*.scene.bin.gz',
                'assets/hk3gtl/models/scene/w03_c9.bin.gz',
                'data/hk3gtl/structures/w10_a3_mask.bin.gz',
                'data/hk3gtl/structures/w12_a3_mask.bin.gz',
                'data/hk3gtl/structures/w*_candidate.bin.gz',
                'data/hk3gtl/structures/compact/*.bin.gz')
    files = {path: path.stat().st_size for pattern in patterns for path in root.glob(pattern)}
    return sorted(((path, size) for path, size in files.items() if size >= 384 * 1024),
                  key=lambda job: (-job[1], job[0]))


def main(root):
    with ThreadPoolExecutor(max_workers=4) as pool:
        for result in pool.map(compress, jobs(root)):
            if result:
                target, before, after = result
                print(f'{target.relative_to(root).as_posix()}: {before} -> {after}', flush=True)


if __name__ == '__main__':
    main(Path(sys.argv[1]))
