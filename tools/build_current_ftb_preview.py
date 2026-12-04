from base64 import b64encode
from io import BytesIO
import json
from pathlib import Path
import sys
from zipfile import ZipFile

from PIL import Image

root = Path(__file__).resolve().parents[1]
source = root / 'src/main/resources'
review_dir = next((root / 'deliveries').glob('0006*FTB逐章审核*'))
jar, minecraft, output = map(Path, sys.argv[1:])
chapter_dir = 'assets/hk3gtl/ftbquests/chapters'
read = lambda path: json.loads(path.read_text(encoding='utf-8-sig'))


def png(raw):
    return 'data:image/png;base64,' + b64encode(raw).decode()


def icon_png(raw):
    image = Image.open(BytesIO(raw)).convert('RGBA')
    if image.height > image.width:
        image = image.crop((0, 0, image.width, image.width))
    image.thumbnail((64, 64), Image.Resampling.NEAREST)
    out = BytesIO()
    image.save(out, 'PNG')
    return png(out.getvalue())


catalog = {row['task']: row for row in read(source / 'data/hk3gtl/guide/quest_catalog.json')['entries']}
chapters = [read(file) for file in sorted((source / chapter_dir).glob('*.snbt'))]
with ZipFile(jar) as pack:
    chapters.append(json.loads(pack.read(chapter_dir + '/hk3_multiblock_patterns.snbt')))

review_names = dict(zip(['hk3_stargate', 'hk3_voltage_01', 'hk3_voltage_02', 'hk3_voltage_03'],
                        ['chapter-stargate.review.json', 'chapter-15-hbv.review.json',
                         'chapter-16-hcv.review.json', 'chapter-17-hrv.review.json']))
review_names.update({entry['snbt'].removesuffix('.snbt'): entry['review']
                     for entry in read(review_dir / 'all-chapters.manifest.json')['chapters']})
start_ids = {'4B5599133D72B718', '4B55BDE780E69245', '4B513DF0FBF2683B', '4B579EC2D054E8A1',
             '4B51A5DD7757E7FA', '4B5146F8FCC2CB66', '4B5D3AE78A2F4B44', '4B52B08CFC461F2C',
             '4B54B1712D2ED530'}


def detection(task):
    kind = task['type']
    if kind == 'item':
        return dict(type=kind, target=task['item'], count=task['count'], detail='检测背包成品，保留物品。')
    if kind == 'fluid':
        return dict(type=kind, target=task['fluid'], count=task['amount'], detail='提交流体后消耗。')
    if kind == 'advancement':
        return dict(type=kind, target=task['advancement'], detail='读取原版进度。')
    if kind == 'checkmark':
        return dict(type=kind, label=task.get('title', '阅读后勾选'), detail='手动勾选。')
    entry = catalog[task['id']]
    value = entry['value']
    if value == 'otto_first_contact_read':
        return dict(type='event', label=task['title'], detail='读取当前研究队里玩家本人读完奥托首信的记录。')
    message = {'research': '读取本队已完成的课题', 'process': '读取本队实际工艺记录',
               'player_event': '读取玩家本人事件记录'}[entry['kind']]
    return dict(type=entry['kind'], target=value, label=task['title'], detail=message + '：' + value)


payload_chapters, external, needed = {}, {}, set()
for chapter in chapters:
    name = chapter['filename']
    branches = {}
    if name in review_names:
        reviewed = read(review_dir / review_names[name])
        historic = read(review_dir / (name + '.snbt'))['quests']
        branches = {old['id']: row['branch'] for old, row in zip(historic, reviewed['quests'])}
    rows = []
    for quest in chapter['quests']:
        quest.setdefault('dependencies', [])
        external[quest['id']] = {'title': quest['title'], 'chapter': chapter['title'], 'name': name}
        branch = branches.get(quest['id'], '本章任务')
        if name == 'hk3_voltage_01' and quest['id'] in start_ids:
            branch = '起步：通讯与采样'
        elif name == 'hk3_multiblock_patterns':
            branch = '领取与使用' if not quest.get('rewards') else '控制器与建材样板'
        rows.append(dict(branch=branch, detection=[detection(task) for task in quest['tasks']]))
        needed.add(quest['icon'])
        needed.update(task.get('item') or task.get('fluid') for task in quest['tasks'] if task['type'] in {'item', 'fluid'})
        needed.update(reward.get('item') or reward.get('icon') for reward in quest.get('rewards', []))
    subtitle = ' · '.join(chapter['subtitle'])
    status = '交付包生成资源' if name == 'hk3_multiblock_patterns' else '项目当前任务源码'
    metadata = dict(title=chapter['title'], subtitle=subtitle, status=status, batch=True,
                    initial_branch='起步：通讯与采样' if name == 'hk3_voltage_01' else '')
    payload_chapters[name] = dict(chapter=chapter, review=dict(metadata=metadata, quests=rows))

external['516498830339A0A9'] = {'title': '我会永远陪着你的', 'chapter': '原包 MAX'}
legacy_icons = {}
for file in sorted((review_dir / 'preview-assets').glob('*icon-map.json')):
    legacy_icons.update(read(file))
labels = {key: icon['label'] for key, icon in legacy_icons.items() if 'label' in icon}
labels.update({key.split('.', 1)[1].replace('.', ':', 1): value for key, value in
               read(source / 'assets/hk3gtl/lang/zh_cn.json').items() if key.startswith(('item.', 'block.', 'fluid.'))})
icons = {}
with ZipFile(jar) as pack, ZipFile(minecraft) as vanilla:
    pack_files, vanilla_files = set(pack.namelist()), set(vanilla.namelist())
    for key in sorted(needed):
        ns, stem = key.split(':', 1)
        texture = f'assets/{ns}/textures/item/{stem}.png'
        if texture in pack_files or texture in vanilla_files:
            data = (pack if texture in pack_files else vanilla).read(texture)
            icons[key] = dict(src=icon_png(data), kind='item-texture')
        elif key in legacy_icons:
            old = legacy_icons[key]
            file = review_dir / old['src']
            if file.is_file():
                icons[key] = dict(src=icon_png(file.read_bytes()), kind=old['kind'])

page = (review_dir / 'preview.template.html').read_text(encoding='utf-8')
page = page.replace('<a id="review-link" href="index.html">表格审核 ↗</a>',
                    '<label class="chapter-menu">切换章节 <select id="chapter-select" aria-label="切换章节"></select></label>')
page = page.replace('</style>', '.chapter-menu{white-space:nowrap}.chapter-menu select{max-width:min(260px,36vw);padding:6px;color:inherit;background:#25242b;border:1px solid #62616a;font:inherit}</style>')
page = page.replace('const {chapter,review,icons,labels,reviewLink}=JSON.parse(document.getElementById(\'preview-data\').textContent);', '''const {chapters,icons,labels,external}=JSON.parse(document.getElementById('preview-data').textContent);
const requested=new URLSearchParams(location.search).get('chapter');
const current=Object.hasOwn(chapters,requested)?requested:'hk3_voltage_01';
const {chapter,review}=chapters[current];
const select=document.getElementById('chapter-select');
for(const [name,entry] of Object.entries(chapters))select.add(new Option(entry.chapter.title+' · '+entry.chapter.quests.length+' 项',name));
select.value=current;select.onchange=()=>location.href='?chapter='+select.value;''')
page = page.replace('const metadata=review.metadata,external=review.external_quests||{};', 'const metadata=review.metadata;')
start = page.index('const dependencyButton=')
end = page.index('\ndocument.title=', start)
page = page[:start] + '''const dependencyButton=dep=>{
 if(byId.has(dep))return '<button class="dependency" data-dependency="'+dep+'">'+esc(byId.get(dep).title)+' ↗</button>';
 const node=external[dep],label=esc(node.chapter+' / '+node.title);
 return node.name?'<a class="dependency" href="?chapter='+node.name+'#'+dep+'">'+label+' ↗</a>':'<span class="dependency">'+label+'</span>';
};''' + page[end:]
page = page.replace("$('review-link').href=reviewLink;", '').replace("$('review-link').insertAdjacentHTML('beforebegin','<a href=\"all-chapters.html\">总目录 ↗</a>');", '')
page = page.replace(":d.type==='event'?d.label:'阅毕';", ":d.label;")
start = page.index(' const note=d.type')
end = page.index('\n return', start)
page = page[:start] + " const note=d.detail;" + page[end:]
page = page.replace("(labels[rw.item]||rw.item)+' × '+rw.count", "(rw.title||labels[rw.item]||rw.item)+(rw.count?' × '+rw.count:'')")
page = page.replace('itemImage(rw.item)', 'itemImage(rw.item||rw.icon)').replace("'<small>'+rw.count+", "'<small>'+(rw.count??'')+")
page = page.replace('无物品奖励', '无任务奖励')
for file in (review_dir / 'preview-assets/ftb').glob('*.png'):
    page = page.replace('preview-assets/ftb/' + file.name, png(file.read_bytes()))
payload = dict(chapters=payload_chapters, icons=icons, labels=labels, external=external)
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(page.replace('__PREVIEW_DATA__', json.dumps(payload, ensure_ascii=False, separators=(',', ':')).replace('</', '<\\/')), encoding='utf-8')
print(f'{len(chapters)} chapters, {sum(len(chapter["quests"]) for chapter in chapters)} quests, {len(icons)} icons')
