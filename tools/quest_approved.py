from pathlib import Path
import json

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'deliveries/0006文案设计_FTB逐章审核_20261116'
PRODUCTION = ROOT / 'src/main/resources/data/hk3gtl/research/approved_industrial_processes.json'


def use_product_task(quest, task, recipe):
    if not recipe or recipe['network_credit'] or recipe['energy_direction'] == 'output':
        return False
    item = quest['icon']
    recipe_item = 'material:soulium/ingot' if item == 'hk3gtl:soulium_ingot' else item
    outputs = {stack['id'] for stack in recipe['item_outputs']}
    inputs = {stack['id'] for field in ('item_inputs', 'item_catalysts') for stack in recipe[field]}
    if recipe_item not in outputs or recipe_item in inputs:
        return False
    task.pop('title', None)
    task.update(type='item', item=item, count=1, consume_items=False, only_from_crafting=False)
    return True


def apply_hbv_start(chapter, entries):
    quests = chapter['quests']
    by_id = {quest['id']: quest for quest in quests}
    intro = by_id['4B5599133D72B718']
    parts = by_id['4B55BDE780E69245']
    phone = by_id['4B513DF0FBF2683B']
    sampling = by_id['4B51A5DD7757E7FA']
    intro.update(x=-8, y=4, subtitle='先接通跨界通信', description=[
        '到达 MAX 后，先拿到个人通讯终端，读完奥托的首信，再制作采样设备。',
        '奥托在信里附上了空气观测资料。先看看那道异常，再动手找样本。'])
    parts.update(x=-4, y=4, dependencies=[intro['id']])
    phone.update(x=-4, y=0, title='个人通讯终端', dependencies=[intro['id']], description=[
        '做齐触控光学面板、双工通信互连模组和低压隔离供电模组，用超时空装配线在 MAX 工况下总装。完整投入见 JEI 的 PH04 配方。',
        '如果你已经有个人通讯终端，把它放进背包即可。给终端充电，拿在手上右键打开。'])
    key = 'otto-first-contact-read'
    quest_id, task_id = '4B579EC2D054E8A1', '4B5A102F6C83D9E2'
    title = '阅读奥托的首信'
    letter = dict(id=quest_id, title=title, subtitle='查看空气观测资料', description=[
        '把任一种 MAX 级电路放进角色背包。若电路在 AE 里，先取出来，等几秒让系统投递来信。',
        '打开个人通讯终端的消息中心，点开「奥托的首信」，翻到末页。读完后任务自动完成，接受或拒绝合作由你决定。'], tasks=[{
        'id': task_id, 'type': 'custom', 'title': title, 'tags': ['hk3gtl_quest_' + key.replace('-', '_')]}],
        dependencies=[phone['id']], icon='minecraft:writable_book', x=0, y=0)
    sampling.update(dependencies=[quest_id], subtitle='用 MAX 工况制作首批采样设备', description=[
        '低温采样腔：在精密组装机里跑 HBV:R01，实际需要 MAX 供电，不用 HBV 设备，也不需要编程电路。',
        '按 JEI 备齐四种流体。氦和三种熔融材料必须同时供给；用普通组装机跑不了这条配方。',
        '差分测量组件：改用超时空装配线跑 HBV:R02，同样使用 MAX 供电。两件成品都放进背包，任务读取成品，不检查制造方式。'])
    quests.remove(parts)
    quests.remove(phone)
    quests[1:1] = [phone, parts, letter]
    entries.append(dict(key=key, kind='player_event', value='otto_first_contact_read',
                        quest=quest_id, task=task_id, chapter=chapter['filename']))


def load_approved():
    manifest = json.loads((SOURCE / 'all-chapters.manifest.json').read_text(encoding='utf-8'))
    recipes = json.loads(PRODUCTION.read_text(encoding='utf-8'))['recipes']
    by_recipe = {recipe['id']: recipe for recipe in recipes}
    fluid_icons = {stack['id'] for recipe in recipes for field in ('fluid_inputs', 'fluid_outputs')
                   for stack in recipe[field] if 'id' in stack}
    files = [('hk3_stargate.snbt', 'chapter-stargate.review.json'),
             ('hk3_voltage_01.snbt', 'chapter-15-hbv.review.json'),
             ('hk3_voltage_02.snbt', 'chapter-16-hcv.review.json'),
             ('hk3_voltage_03.snbt', 'chapter-17-hrv.review.json')]
    files.extend((chapter['snbt'], chapter['review']) for chapter in manifest['chapters'])
    approved, additions = [], []
    for filename, review_file in files:
        chapter = json.loads((SOURCE / filename).read_text(encoding='utf-8'))
        review = json.loads((SOURCE / review_file).read_text(encoding='utf-8'))
        prefix = 'stargate' if filename == 'hk3_stargate.snbt' else chapter['subtitle'][0].split('-')[-1].lower()
        plan = json.loads((SOURCE / (prefix + '-detection.plan.json')).read_text(encoding='utf-8'))
        by_key = {q['key']: q for q in review['quests']}
        by_id = {entry['quest']: by_key[entry['key']] for entry in plan['entries']}
        for quest in chapter['quests']:
            if quest['icon'] in fluid_icons or any(task.get('fluid') == quest['icon'] for task in quest['tasks']):
                quest['icon'] += '_bucket'
            source = by_id[quest['id']]
            custom_count = sum(task['type'] == 'custom' for task in quest['tasks'])
            for index, (task, detection) in enumerate(zip(quest['tasks'], source['detection'])):
                if task['type'] not in ('custom', 'checkmark'):
                    continue
                key = source['key'] + ('-task-' + str(index + 1) if custom_count > 1 else '')
                if detection['type'] == 'event':
                    kind = 'player_event' if filename == 'hk3_stargate.snbt' else 'process'
                    value = '|'.join(detection.get('alternatives', [detection['target']]))
                    if kind == 'process' and use_product_task(quest, task, by_recipe.get(value)):
                        continue
                else:
                    kind = 'research' if detection['type'] == 'research' else 'reading'
                    value = detection['target'] if kind == 'research' else ''
                tag = 'hk3gtl_quest_' + key.lower().replace('-', '_')
                task['tags'] = list(dict.fromkeys(task.get('tags', []) + [tag]))
                if task['type'] == 'custom':
                    task['title'] = detection['label']
                additions.append(dict(key=key, kind=kind, value=value, quest=quest['id'],
                                      task=task['id'], chapter=chapter['filename']))
        if filename == 'hk3_voltage_01.snbt':
            apply_hbv_start(chapter, additions)
        approved.append(chapter)
    return approved, additions
