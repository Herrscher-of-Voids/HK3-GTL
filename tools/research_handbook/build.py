# coding: utf-8
from pathlib import Path
from zipfile import ZipFile
from collections import defaultdict
from html import escape
import argparse, base64, json, hashlib, re

parser=argparse.ArgumentParser(description='从交付 JAR 生成离线研究教程。')
parser.add_argument('jar', type=Path)
parser.add_argument('output', type=Path)
args=parser.parse_args()
sha=hashlib.sha256(args.jar.read_bytes()).hexdigest()
z=ZipFile(args.jar); paths=set(z.namelist()); base='data/hk3gtl/research/'
mod=z.read('META-INF/mods.toml').decode('utf-8').split('[[mods]]',1)[1].split('[[',1)[0]
version=re.search(r'^\s*version\s*=\s*"([0-9]+(?:\.[0-9]+)+(?:-[a-zA-Z0-9.-]+)?)"',mod,re.M)[1]
def read(path):return json.loads(z.read(path))
def res(name,key):return read(base+name+'.json')[key]
def byid(rows):return {r['id']:r for r in rows}
cat=byid(res('research_catalog','topics')); exe=byid(res('research_execution','topics')); costs=byid(res('research_costs','topics'))
stories={r['id']:r['text'] for r in res('research_story','chapters')}
names=read('data/hk3gtl/guide/tutorial_names.json'); machines=names['machines']; materials=names['materials']; lang=read('assets/hk3gtl/lang/zh_cn.json'); icons=res('research_icons','icons')
ap=read(base+'approved_industrial_processes.json'); obsolete=set(ap['superseded_ids']+ap['replacement_ids']); prefixes=tuple(ap['superseded_prefixes'])
def old(k):return any(s in obsolete or s.startswith(prefixes) for s in [k]+[k[i+1:] for i,c in enumerate(k) if c=='/'])
plans=byid(p for n in sorted(paths) if n.startswith(base) and n.endswith('_processes.json') and 'approved_industrial' not in n for p in read(n)['recipes'] if not old(p['id'])); plans.update(byid(ap['recipes'])); plans={k:p for k,p in plans.items() if p['role'] not in {'I19','I20','I21','I22'}}; plans.update(byid(res('reactor_fuel_processes','reactor_recipes')))
intro_names={'gtlcore:max_sensor':'MAX 传感器','minecraft:paper':'纸','gtceu:platinum_foil':'铂箔','gtceu:helium':'氦','gtceu:grade_16_purified_water':'16 级纯化水','gtceu:graphene_dust':'石墨烯粉','gtceu:graphene_foil':'石墨烯箔','gtceu:fullerene_dust':'富勒烯粉','gtceu:carbon_nanotubes_dust':'碳纳米管粉','gtceu:fullerene_polymer_matrix_pulp':'富勒烯聚合物基体浆料','gtceu:fullerene_polymer_matrix_pulp_foil':'富勒烯聚合物基体浆料箔','gtceu:lanthanum_embedded_fullerene_dust':'镧嵌入型富勒烯粉','gtceu:platinum_dust':'铂粉','gtceu:silicon_dioxide_dust':'二氧化硅粉','gtceu:sodium_hydroxide_dust':'氢氧化钠粉','gtceu:liquid_air':'液态空气'}
intro_names.update({'minecraft:diamond':'钻石','kubejs:cosmic_singularity':'宇宙奇点','gtceu:fine_soulium_wire':'魂钢细线','gtceu:circuits/max':'MAX 级电路'})

machines.update({'GT_ASSEMBLER':'组装机','GT_CANNER':'装罐机','GTL_PRECISION_ASSEMBLER':'精密组装机','GTL_SUPRACHRONAL_ASSEMBLY_LINE':'超时空装配线','NETWORK_INJECTION':'崩坏能网络注入器'})
intro_names.update({
 'kubejs:nuclear_clock':'核时钟','kubejs:nuclear_star':'核能之星','kubejs:optical_ram_chip':'光学 RAM 晶片',
 'kubejs:supracausal_circuit_board':'超因果电路基板','kubejs:supracausal_printed_circuit_board':'超因果印刷电路基板',
 'kubejs:diffractor_grating_mirror':'衍射光栅镜','kubejs:non_linear_optical_lens':'非线性光学透镜',
 'kubejs:optical_printed_circuit_board':'光学印刷电路基板','kubejs:optical_processing_core':'光学 CPU','kubejs:x_ray_waveguide':'X 射线导波管',
 'gtceu:cosmicneutronium_single_cable':'单股宇宙中子素线缆','gtceu:infinity_frame':'无尽框架','gtceu:long_transcendentmetal_rod':'超时空金属长杆',
 'gtceu:neutronium_large_fluid_pipe':'大型中子素流体管道','gtceu:sapphire_lens':'蓝宝石透镜',
 'forge:plates/soulium':'魂钢板','gtceu:tritanium_ring':'三钛环','gtceu:neutronium_screw':'中子素螺丝',
 'gtceu:transcendentmetal_ring':'超时空金属环','gtceu:transcendentmetal_rotor':'超时空金属转子',
})

def display(id):
    k=id.lstrip('#'); ns,s=k.split(':',1) if ':' in k else ('hk3gtl',k)
    if k in materials:return materials[k]
    if k in intro_names:return intro_names[k]
    for prefix in ('item','block','fluid','material','fluid_type'):
        label=lang.get(f'{prefix}.{ns}.{s}');
        if label:return re.sub('§.', '', label).replace('%s',s.rsplit('_',1)[-1].upper())
    if ns=='material' and '/' in s:
        a,b=s.split('/'); m={'soulium':'魂钢','honkai_adaptive_alloy':'崩坏能适配合金'}.get(a,lang.get('material.hk3gtl.'+a,a));return m+{'plate':'板','foil':'箔','frame':'框架','rod':'杆','dust':'粉','fine_wire':'细线','ingot':'锭'}.get(b,b)
    return (material_icons.named(k) if ':' in k else None) or id

def link(t):return f'<a href="#{t}">{escape(cat[t]["title"])}</a>'
def links(ts):return '、'.join(link(t) for t in dict.fromkeys(ts)) or '无前置课题'
def fmt(n):return f'{int(n):,}'
def span(label,body):return f'<div class="field"><dt>{label}</dt><dd>{body}</dd></div>'
def duration(n):
 hours,rest=divmod(n/20,3600)
 mins,seconds=divmod(rest,60)
 clock=' '.join(f'{value:g} {unit}' for value,unit in ((hours,'小时'),(mins,'分钟'),(seconds,'秒')) if value)
 return f'{fmt(n)} tick（20 TPS 时 {clock}）'
def tags(arr):return things([make_i(v['tag'],v['count']) for v in arr])
def things(arr,fluid=False):
 return '；'.join(f'<span class="ingredient">{image(v["id"]) if not fluid else ""}{escape(display(v["id"]))} '+(f'{fmt(v["amount"])} mB' if fluid else f'×{fmt(v["count"])}')+'</span>' for v in arr)
def make_i(id,count):return {'id':id,'count':count}
def make_f(id,amount):return {'id':id,'amount':amount}
# The registered versions of these two experiments are furnished by Java.
ZH='零一二三四五六七八九'
fwords='''all_fourteen_wonders 十四座奇观工程实绩
anchor_basic 基础稳定锚运行
anchor_enhanced 强化稳定锚运行
binding_test 约束测试
bounded_computation 有界演算验证
circuit_etching 电路蚀刻
circuit_packaging 电路封装
cocoon_authorization 终焉之茧的一审许可
composite_production 复合材料生产
compression_test 压缩测试
contradiction_retest 矛盾样本复核
coordinate_solution 坐标解析
cross_domain_report 跨域报告
cross_machine_order 跨机生产核验
cryogenic_test 极低温测试
crystal_growth 结晶生长
distinct_legacy_sources 不同世界泡的遗留资料
distinct_mining_routes 不同采掘航线
divine_key_assembly 神之键部件装配
drone_assembly 无人装备装配
drone_return 无人机采掘返航
electromagnetic_test 电磁测试
energy_collection 能量态采集
enhanced_beacon_signal 强化信标信号
first_mining_legacy 首份采掘遗留资料
flame_test 火焰测试
flow_test 流动测试
formal_communication 正式跨界通信
gas_collection 气态采集
gas_exhaust 尾气处理
gas_purification 气体净化
hw_injection 崩坏能注入
hw_load 崩坏能实际负载
hyperion_engineering 休伯利安工程
imaginary_anchor 虚数锚定
imaginary_observation 虚数观测
lab_four_interface 四阶研究所接口核验
large_reactor_load 大型反应堆负载
liquid_collection 首次液态采样
energy_dispatch 节电生产
energy_dispatch_multiple 双负载节电生产
medium_reactor_load 中型反应堆负载
nano_assembly 纳米装配
nano_building 纳米构件生产
nano_coating 抗侵蚀纳米包覆
nano_control 纳米控制
phase_conversion 相变释能
prefabrication 奇观构件预制
reactor_load 反应堆装料
reactor_spent_rod 乏燃料棒产出
real_capture 真实世界泡捕获
real_termination 真实世界泡终止
recovery_heat 热冷却液回收
recovery_medium 废介质回收
recovery_spent_rods 乏燃料后处理
ship_acceptance 舰船工程验收
ship_archive 舰船档案回收
ship_components 舰船部件制造
simulation_created 模拟世界泡构筑
simulation_full_chain 模拟世界泡全流程
simulation_stabilized 模拟世界泡稳定
solid_collection 固态采集
soulium_polymerization 魂钢聚合
soulium_precursor 魂钢前驱体生产
soulium_processing 魂钢精密加工
soulium_reconstruction 魂钢重构
substrate_growth 基板生长
three_domain_difference 三领域差异分析
three_domains 三领域联合分析
ultimate_reactor_load 究极反应堆负载
ultra_reactor_load 超大型反应堆负载
vessel_shell 容器壳体生产
wonder_application 奇观应用
world_maintenance 世界维系'''
flabel=dict(v.split(' ',1) for v in fwords.splitlines());flabel.update({f'wonder_W{i:02}':f'{machines[f"W{i:02}"]}工程记录' for i in range(1,16)})
def factlink(k):return f'<a href="#fact-{k}">{escape(flabel[k])}</a>'
manual={
 'reactor_spent_rod':'让本队的反应堆消耗燃料并正常输出对应乏燃料棒。下方列出可用燃料；刚装料、停机或堆芯熔毁时产出的破损棒，都不会补这份记录。',
'liquid_collection':'在 I01-1 完成从液态空气采集崩坏能的整批工艺，见 RN-HED。控制器绑定的玩家须已取得奥托观察资料。',
'formal_communication':'用手机打开当前团队的奥托首信，由队长或有权代表队伍的玩家预览并确认回信，等奥托回复。同意或拒绝合作都会登记；只读信、个人补谈或旧队的往来历史不会登记本队的正式通信。',
'cocoon_authorization':'通过一审，取得本队的终焉之茧许可。',
'anchor_basic':'在 I36 开启连续稳定场并成功供电，让基础场至少实际运行一刻。',
'anchor_enhanced':'完成 RN-JOK，把仿制犹大的誓约放进 I36 的输入总线，供足强化场功率，等它实际运行。',
'hw_load':'让绑定付款玩家的负载机器真正工作一刻，同时成功结算正数 EU 和 HW。仅向电网充值不会留下负载记录。',
'energy_dispatch':'保持 I41 成型并加载；让同队一台 HK3 多方块在减耗时实际扣电并出料，自动取得记录。',
'energy_dispatch_multiple':'保持 I41 成型并加载；让同队两台不同的 HK3 多方块在减耗时各完成一批生产，系统自动记录。',
'lab_four_interface':'先让四阶研究所 S04 真正完成一次正式研究（独立实验不算），再完成三领域联合分析，在 I43 运行四阶接口分析。',
'bounded_computation':'本队先取得首次液态采样。在 I32 做有界演算，再到 I43 验证该批结果。',
'contradiction_retest':'先有三领域联合分析，再依次完成矛盾来源取样、样本复测和最终复核。',
'cross_machine_order':'保持 I41 成型并加载，先让一台同队 HK3 多方块出料，再让另一台消耗同种物料并完成出料。系统自动匹配记录，最后在 I43 完成跨机调度顺序验证。',
'all_fourteen_wonders':'同一队须在前十四座奇观各完成一次指定工程。逐座检查下面的记录；摆好外壳或反复运行同一座不会补齐其他奇观。',
'drone_return':'在 I26 让无人机对真实世界泡完成采掘，并结算返航批次。',
'distinct_mining_routes':'用 I26 完成至少两条采掘航线，目标须为两个不同的真实世界泡。',
'first_mining_legacy':'用 I26 完成一次真正带回遗留资料的采掘。普通资源回收不算。',
'distinct_legacy_sources':'在两个不同的真实世界泡各采得遗留资料；重复采同一个目标不算。',
'ship_archive':'让 I26 的真实采掘结算带回舰船档案，不能用普通遗留资料替代。',
'real_capture':'用 I27 捕获一个已定位的真实世界泡并结算。',
'real_termination':'用 I28 终止已封存的真实世界泡并完成回收。封存件最多堆叠 64 个，每批仍用 1 个。旧件可从 ME 取到主背包一次，再存回尝试合并。',
'simulation_created':'完成 RN-SWC 后，用 I29 生产不稳定模拟世界泡。构筑成功会同时记入本队的世界泡记录和 RN-SWS 的实验凭据；后期 W14 完成的有效构筑也可登记。',
'simulation_stabilized':'先用 I29 构筑，再用 I30 稳定同一个模拟世界泡，等稳定批次入账。',
'simulation_full_chain':'对同一个模拟世界泡依次完成构筑（I29）、稳定（I30）、终止回收（I31）；丢弃或换另一个目标都不能补全这条记录。',
'三域':'先取得本队三个不同批次：首次液态采样、模拟世界泡构筑、虚数观测。'}
manual['three_domains']=manual['三域']+'在 I32 完成三领域联合分析。';manual['three_domain_difference']=manual.pop('三域')+'在 I32 运行三领域差异分析。'
manual_ids={'bounded_computation':['industrial_bounded_computation','industrial_bounded_result_verification'],'contradiction_retest':['industrial_contradictory_source_sampling','industrial_contradiction_sample_retest','industrial_contradiction_review'],'cross_machine_order':['industrial_cross_machine_order_verification'],'lab_four_interface':['industrial_lab_four_interface_analysis'],'three_domains':['industrial_three_domain_analysis'],'three_domain_difference':['industrial_three_domain_difference'],'simulation_created':['industrial_simulated_world_construction'],'liquid_collection':['approved_hbv_r11'],'simulation_stabilized':['industrial_simulated_world_stabilization'],'simulation_full_chain':['industrial_simulated_world_construction','industrial_simulated_world_stabilization','industrial_simulated_world_termination'],'real_capture':['industrial_world_bubble_capture'],'real_termination':['industrial_world_bubble_termination']}
extra={'enhanced_beacon_signal':'I44 的强化观测除 RN-QLE 外，还要本队的一审许可。基础信标校准不能代替。','cross_domain_report':'取四座奇观的实际运行记录（奇观观测阵列、空间校准模块、专属研究母机、世界泡轮回引擎），再回到空间校准模块做跨域验证。','recovery_medium':'介质损耗优化需要的三份证据之一：在崩坏能离心分离中心运行废稳定介质再生。','recovery_heat':'介质损耗优化需要的三份证据之一：在崩坏能离心分离中心运行热工业冷却液再调理。','recovery_spent_rods':'介质损耗优化需要的三份证据之一：在稳定介质再生塔运行普通乏燃料有限后处理。'}

def special_plan(id,role,need,circ,ticks,items,outs,fin=(),fout=()):
 return dict(id=id,role=role,requirements=[need],circuit=circ,ticks=ticks,energy_tier=14,energy_direction='input',input_eut=2013265920,item_inputs=[make_i(*x) for x in items],item_outputs=[make_i(*x) for x in outs],fluid_inputs=[make_f(*x) for x in fin],fluid_outputs=[make_f(*x) for x in fout],title=exe['RN-DMT' if role=='I07' else 'RN-CFR']['title'])
custom={'RN-DMT':special_plan(exe['RN-DMT']['recipe'],'I07','RN-BCE',1,800,[('hk3gtl:prototype_honkai_detector',1),('hk3gtl:honkai_reference_sample',4),('hk3gtl:analyzed_honkai_sample',4),('minecraft:paper',16),('gtceu:platinum_foil',16)],[('hk3gtl:prototype_honkai_detector',1),('hk3gtl:honkai_detector_calibration_report',1)]),'RN-CFR':special_plan(exe['RN-CFR']['recipe'],'I17','RN-HFB',6,2800,[('hk3gtl:honkai_energy_crystal',128),('hk3gtl:fuel_matrix',16),('hk3gtl:concentrated_honkai_impurity',4),('hk3gtl:honkai_adapted_circuit_substrate',8)],[('hk3gtl:fuel_blending_residue',8)],[('liquid_honkai_fuel',1200),('honkai_stabilization_medium',400),('honkai_coolant',300)],[('concentrated_liquid_honkai_fuel',800),('fuel_refining_residual',300),('hot_honkai_coolant',300)])}
special_names={
 'RN-DMT':'试作型崩坏能探测器对照校准',
 'RN-CFR':'液态燃料浓缩',
 'RN-SWS':'模拟世界泡构筑',
}
lab_experiments={
 'RN-ALE':(14,[('设施负载试验',240,[('minecraft:paper',16)],[('forge:plates/soulium',64),('gtceu:fine_soulium_wire',64),('hk3gtl:etched_circuit_layer',16),('hk3gtl:sensor_hrv',2)])]),
 'RN-OPR':(14,[('核对三条回收记录',180,[('minecraft:paper',3)],[])]),
 'RN-ERM':(19,[('先做普通演算',600,[('gtceu:circuits/max',2),('minecraft:paper',4)],[]),('再做核心辅助演算',600,[('gtceu:circuits/max',2),('minecraft:paper',4)],[('hk3gtl:imitation_corruption_core',1)])]),
 'RN-SIR':(19,[('奇点约束验证',216,[('minecraft:paper',2)],[('hk3gtl:voltage_machine_casing_qcv',1)])]),
}
voltage='ULV LV MV HV EV IV LuV ZPM UV UHV UEV UIV UXV OpV MAX HBV HCV HRV HDV QSV QCV QEV QAV IMV ICV IRV IWV WFV WSV CIV CEV'.split()

def amperage(tier):return int(480*4**(tier-3)) if tier<30 else 2**63-1

from io import BytesIO
from PIL import Image, ImageEnhance,ImageDraw
from functools import lru_cache
from itertools import groupby
import material_icons
E=escape

def tex(path):return Image.open(BytesIO(z.read(path))).convert('RGBA')
def cube(front,shell):
    front=front.resize((32,32),Image.Resampling.NEAREST);shell=shell.resize((32,32),Image.Resampling.NEAREST);face=Image.alpha_composite(shell,front)
    dest=Image.new('RGBA',(64,64)); px=dest.load()
    for y in range(63):
        for x in range(64):
            a=(x-32)/31; t=(y-1)/14
            if abs(a)<=1 and abs(a)<=t<=2-abs(a):
                u,v=(t+a)/2,(t-a)/2; src=shell;shade=1.06
            elif -1<=a<0 and 2+a<=t<2+a+2.35:
                u,v=a+1,(t-2-a)/2.35;src=face;shade=1
            elif 0<=a<=1 and 2-a<=t<2-a+2.35:
                u,v=a,(t-2+a)/2.35;src=shell;shade=.68
            else:continue
            r,g,b,alpha=src.getpixel((min(31,max(0,int(32*u))),min(31,max(0,int(32*v)))));px[x,y]=(min(255,int(r*shade)),min(255,int(g*shade)),min(255,int(b*shade)),alpha)
    return dest
shell=tex('assets/hk3gtl/textures/block/casings/industrial_controller_shell.png');overlays=[s for s in sorted(paths) if '/textures/block/overlay/' in s and s.endswith('/overlay_front.png') or '/textures/block/overlay/' in s and s.endswith('/overlay_front_inactive.png')];overlays+=[s for s in sorted(paths) if '/textures/block/overlay/' in s and s.endswith('/overlay_front') and s not in overlays];overlaydir='assets/hk3gtl/textures/block/overlay/'
art={};
def store(key,img):
 f=BytesIO();img.save(f,'PNG',optimize=True);art[key]=base64.b64encode(f.getvalue()).decode();return key
@lru_cache(None)
def machine_art(role):
 key='mac-'+role; stem={'I01-1':'i01','I37':'i35','H01':'hyperion_flagship'}.get(role,role.lower().replace('-','_')); alts=sorted([p for p in paths if p.startswith(overlaydir+stem) and (p[len(overlaydir)+len(stem):].startswith(('_','/'))) and p.endswith('/overlay_front.png')],key=lambda s:(('appearance_' not in s and 'unique_' not in s),len(s))); precise=[p for p in alts if re.fullmatch(re.escape(stem)+r'(?:_(?:appearance_.+|unique_.+|v\d+|puppetry_.+))?',p.split('/')[-2])];
 if not precise:return ''
 return store(key,cube(tex(precise[0]),shell))
def cube_research_computer():
 return cube(tex('assets/hk3gtl/textures/block/research_computer_r12/front.png'),tex('assets/hk3gtl/textures/block/research_computer_r12/side.png'))
@lru_cache(None)
def item_art(id):
 stem=id.split(':')[-1]; file='assets/hk3gtl/textures/item/'+stem+'.png'
 if stem=='i45_imitation_thousand_realms_train':return machine_art('I45')
 if stem=='research_point_computer':return store('it-'+stem,cube_research_computer())
 if 'circuits/' in id:
  path='data/forge/tags/items/circuits/'+id.split('/')[-1]+'.json'
  if path in paths:return item_art(read(path)['values'][0])
 external=material_icons.picture(id)
 if external:return store('it-'+re.sub('[^a-z0-9_-]','-',id),external)
 if file not in paths:
    mdl='assets/hk3gtl/models/item/'+stem+'.json'
    if mdl in paths:
     layer=read(mdl).get('textures',{}).get('layer0','');file='assets/'+layer.replace(':','/textures/')+'.png'
 if file not in paths:return ''
 im=tex(file);w,h=im.size
 if h>w:im=im.crop((0,0,w,w))
 im.thumbnail((40,40),Image.Resampling.NEAREST);return store('it-'+stem,im)
def art_tag(key,cl=''):return f'<i aria-hidden="true" class="sprite {key} {cl}"></i>' if key else ''
def machine(role):return f'<span class="machine">{art_tag(machine_art(role))}<b>{E(machines.get(role,role))}</b></span>'
def image(id,cls='ico'):return art_tag(item_art(id),cls)
def uniq(xs):return list(dict.fromkeys(xs))
def fragment(s):
 parts=re.split(r'(RN-[A-Z0-9]+|(?<![A-Za-z0-9])(?:[ISWH]\d{2}(?:-\d)?)(?![A-Za-z0-9]))',s)
 return ''.join(link(x) if x in cat else machine(x) if x in machines else E(x) for x in parts)
def factlinks(keys):return '、'.join(factlink(k) for k in keys)
used=defaultdict(list);writers=defaultdict(list); successors=defaultdict(list)
for t,c in cat.items():
 for pre in c['prerequisites']:successors[pre].append(t)
for r,p in plans.items():
 for f in p.get('facts',[]):writers[f].append(p)
for t,e in exe.items():
 for f in uniq(e['facts']+plans.get(e['recipe'],{}).get('required_facts',[])):used[f].append(t)
facts=sorted(set(used)|{f for p in plans.values() for f in p.get('required_facts',[])}|set(writers)); assert all(f in flabel for f in facts)
rolesBy={m:t for t,v in exe.items() for m in v['unlocks']}

def plan_rows(p,compact=False):
 role=p['role']; circuit=p.get('circuit',0); h=[span('设备' if compact else '实验设备',machine(role))]
 h.append(span('编程电路',f'<strong>{circuit} 号</strong>（不消耗）' if circuit else '这条配方不要求编号'))
 for k,label,fluid in [('item_inputs','物品输入',False),('item_catalysts','不消耗的样品或工装',False),('fluid_inputs','流体输入',True),('item_outputs','物品输出',False),('fluid_outputs','流体输出',True)]:
    if p.get(k):h.append(span(label,things(p[k],fluid)))
 if p.get('chanced_item_outputs'):
    h.append(span('概率产物','；'.join(f'{E(display(v["id"]))} ×{fmt(v["count"])}（基础概率 {v["chance"]/100:g}%）' for v in p['chanced_item_outputs'])))
 tier=p['energy_tier']; hw=p.get('input_hw',0)
 power=('发电 '+fmt(p.get('output_eut',amperage(tier))) if p.get('energy_direction')=='output' else fmt(p.get('input_eut') or amperage(tier)))+' EU/t'
 if hw>0:power+=f'，另需 {fmt(hw)} HW/t 崩坏能'
 h.append(span('配方基础条件',f'{voltage[tier]} · {power} · {duration(p["ticks"])}'))
 return ''.join(h)

named_recipes={
 'industrial_simulated_world_construction':'模拟世界泡构筑','industrial_simulated_world_stabilization':'模拟世界泡稳定',
 'industrial_simulated_world_termination':'模拟世界泡终止回收','industrial_world_bubble_capture':'真实世界泡捕获',
 'industrial_world_bubble_termination':'真实世界泡终止回收','industrial_bounded_computation':'有界演算',
 'industrial_bounded_result_verification':'有界演算结果验证','industrial_contradictory_source_sampling':'矛盾来源取样',
 'industrial_contradiction_sample_retest':'矛盾样本复测','industrial_contradiction_review':'矛盾来源最终复核',
 'industrial_cross_machine_order_verification':'跨机调度顺序验证','industrial_lab_four_interface_analysis':'四阶研究所接口分析',
 'industrial_three_domain_analysis':'三领域联合分析','industrial_three_domain_difference':'三领域差异分析',
 'bootstrap_voltage_machine_casing_wfv':'首批 WFV 机械方块','approved_ph04':'个人通讯终端总装','approved_hbv_r04':'一阶崩坏能采集塔控制器',
}

def recipe_name(p,default):
 name=re.sub(r'^[ISWH]\d{2}(?:-\d)?\s+', '',p.get('title',''))
 return named_recipes.get(p['id']) or (name if name and not re.fullmatch(r'[a-z0-9_.:/-]+',name) else default)

source_text={
 'RN-FRP':'首批普通崩坏燃料棒做好后，在崩坏能样本光谱分析阵列抽检。上方可展开查看首批燃料棒做法。',
 'RN-CFR':'浓缩崩坏能燃料精制厂实际产出浓缩液态崩坏燃料时自动记录。',
 'RN-IOP':'同一个模拟世界泡做完构筑、稳定、终止回收；对两个不同的真实世界泡各完成一次采掘。然后在遗留技术逆向实验室做下面的实验。',
}
success_text={
 'RN-HED':'采集塔实际消耗 1,000,000 mB 液态空气并产出 100 mB 液态崩坏能后就会登记。读完奥托首信即可进行采样，回复是否合作不影响采样。',
 'RN-CFR':'浓缩厂完成本页这条配方，输出浓缩液态崩坏燃料及副产物后登记。要补本队实验，需再运行这一批。',
 'RN-IOP':'实验完成后，输出仓返还世界模型载体，本队同时取得虚数联系初观的实验凭据。核对编程电路和已经完成的世界泡批次。',
 'RN-TAA':'取得前十四座奇观、舰船和跨域验证的记录，再完成本次验收实验并取回样件，即可回研究母机开题。圣座本身的工程记录无需提前取得。',
 'RN-OPR':'三条不同回收工艺都结算以后，还要在研究所做完这次 180 tick 的核验。研究终端显示「实验凭据：已取得」时就可以付款。',
 'RN-ERM':'普通演算结束后会保留基线。回同一台研究所完成核心辅助演算，等「实验凭据：已取得」再付款。',
 'RN-SIR':'验证结束后，终端会显示「实验凭据：已取得」。点「领取待退材料」取回 QCV 机械方块，再从正式研究的两个付款入口中选一个。',
}

def lab_steps(t):
 e=exe[t]; lab=e['executor']; tier,parts=lab_experiments[t]; out=[span('先完成这些研究',links(cat[t]['prerequisites']))]
 if e['facts']:out.append(span('先补齐这些记录',factlinks(e['facts'])))
 out.append(span('去哪操作',machine(lab)+'，或同队更高阶普通研究所。打开课题后点「开始独立实验」。'))
 if lab in rolesBy:out.append(span('研究所怎么解锁',link(rolesBy[lab])))
 out.append(span('材料放哪里','把每步所需物品放进自己的主背包。终端点击开始时从背包取走材料。研究所内的这类实验不使用编程电路。'))
 for action,ticks,consumed,returned in parts:
    items='消耗：'+things([make_i(*x) for x in consumed])+'。'
    if returned:items+='实验结束可领取：'+things([make_i(*x) for x in returned])+'。'
    out.append(span(action,f'{items}<br>供电：{voltage[tier]} · {fmt(amperage(tier))} EU/t · {duration(ticks)}。'))
 if t=='RN-ERM':out.append(span('两段怎么接','准备共 4 个 MAX 级电路、8 张纸和 1 个仿制侵蚀核心。第一段完成后留在原研究所，再点一次「开始独立实验」，第二段会另外暂收核心。两段实验各计时，加速模块不缩短实验。领取材料时取回核心。'))
 elif any(part[3] for part in parts):out.append(span('样件怎么取回','实验结束后点终端的「领取待退材料」。只有列为消耗的材料不返还。'))
 return ''.join(out)

def prerequisite_recipe(p,title):
 return f'<details class="sourceplan"><summary>{E(recipe_name(p,title))} · {E(machines.get(p["role"],p["role"]))}</summary><dl>'+span('这条配方的前置研究',links(p['requirements']))+(span('还需这些记录',factlinks(p['required_facts'])) if p.get('required_facts') else '')+plan_rows(p,True)+'</dl></details>'

def step1(t):
 e=exe[t]; r=e['recipe']
 if t in lab_experiments:
    return lab_steps(t)+span('完成标志',success_text.get(t) or fragment(e['success']))
 p=custom.get(t) or plans['industrial_simulated_world_construction' if t=='RN-SWS' else r]
 req=uniq(p.get('requirements',[])+e['prerequisites']); records=uniq(e['facts']+p.get('required_facts',[]))
 if t=='RN-SWS':records=[f for f in records if f!='simulation_created']
 h=[span('这一步先解锁',links(req))]
 if records:h.append(span('先补齐这些记录',factlinks(records)))
 if t=='RN-HED':h.append(span('采样的额外条件','先打开奥托首信。采集塔会检查绑定玩家是否已取得来信里的观测资料，塔和研究所也须属于同一队。<a href="#start">查看从做手机开始的步骤</a>。'))
 if p['role'] in rolesBy and rolesBy[p['role']] not in req:h.append(span('设备怎么解锁',link(rolesBy[p['role']])))
 if t=='RN-FRP':h.append(span('首批普通崩坏燃料棒怎么来',''.join(prerequisite_recipe(plans[r],'首批燃料组件') for r in ('approved_hdv_p01','approved_hdv_p02','approved_hdv_p03'))))
 if t=='RN-WMS':h.append(span('世界维系试验平台首次搭建','先用下面的配方做首批 WFV 机壳。平台成型后也要实际运行，产出工程样本。'+prerequisite_recipe(plans['bootstrap_voltage_machine_casing_wfv'],'首批 WFV 机械方块')))
 h.append(span('实验从哪里来',fragment(source_text.get(t,e['source']))))
 h.append(span('在 JEI 里找什么',E(recipe_name(p,special_names.get(t,cat[t]['title']+'的专用实验')))+'。按设备类别、投入物、产物和电路编号核对，尤其留意同一台机器上的近似配方。'))
 h.append(plan_rows(p))
 ok=success_text.get(t) or fragment(e['success'].replace('运行期间持续消耗EU与HW。',''))
 h.append(span('游戏怎样认定完成',ok))
 if t=='RN-SWS':h.append(span('顺序容易弄反','构筑完成就给本题实验凭据。稳定控制器由本题的正式研究解锁，先付费研究，再稳定刚构筑的世界泡。'))
 return ''.join(h)

singularity_inputs=[
 ('hk3gtl:circuit_encapsulation_part',1_000_000),('hk3gtl:nano_joint_isolation_membrane',1_000_000),
 ('hk3gtl:ceramic_feedthrough_array',100_000),('hk3gtl:soulium_data_substrate',100_000),
 ('hk3gtl:dielectric_edge_sealing_strip',100_000),('hk3gtl:liquid_honkai_energy',1_000_000_000),
 ('hk3gtl:circuit_growth_medium',100_000_000),
]

def singularity_rewards():
 rows=''.join('<tr><td>'+image(id)+E(display(id))+'</td><td>'+fmt(n)+(' mB' if i>=5 else ' 个')+'</td></tr>' for i,(id,n) in enumerate(singularity_inputs))
 return span('无限元件怎么做','在增强版的<strong>无限奇点压缩器</strong>中，七种投入各有一条独立配方。选一种投入，每批产出 1 个存储该物料的 ME 无限元件。配方无需编程电路；基础功率 88,919,244,800 EU/t，基础耗时 '+duration(24_000)+'。<table class="materials"><thead><tr><th scope="col">每条配方只用一种材料</th><th scope="col">每批投入量</th></tr></thead><tbody>'+rows+'</tbody></table>')

def topic(t):
 c,e,k=cat[t],exe[t],costs[t]; dc=c['lab']; lab=c['formalExecutor'].split()[0]; role='I29' if t=='RN-SWS' else e['executor']
 dedicated=lab=='W13'; optional=c.get('optional',False)
 place=machine(lab)+(f'。先完成{link("RN-ASR")}并通过二审，确认结构成型、已绑定并开启工作。进研究页点「切换制造／研究模式」，确认处于专属研究模式。' if dedicated else '（最低第'+ZH[dc]+'阶），或同队更高阶的普通研究所。')
 if lab in rolesBy and not dedicated:place+=' 建造许可来自'+link(rolesBy[lab])+'。'
 buttons='「研究点开题」或「材料开题」' if dedicated else '「使用研究点开始研究」或「使用材料开始研究」'
 quote='备齐材料或研究点，打开控制器，选中本课题并点击'+buttons+'。材料从玩家主背包扣除，实际数量以终端报价为准。'
 formal=span('正式开题的前置研究',links(c['prerequisites']))+span('实验凭据',('研究页的验收凭据显示 ✓ 后可继续。' if dedicated else '第一步做完，研究终端应显示「实验凭据：已取得」。若仍缺凭据，核对第一步的机器、配方和所属队伍。'))+span('在哪开题',place)+span('付一种费用',f'<strong>{fmt(k["points"])} 个人研究点</strong>，或以下基础材料：'+tags(k['materials']))+span('到哪点按钮',quote)+span('正式研究基础条件',fmt(k['eut'])+' EU/t · '+duration(k['ticks'])+'。保持设施加载、有电，直到页面显示'+('「正式研究完成」。' if dedicated else '「研究已完成」。'))
 after=span('完成以后解锁什么',fragment(c['result']))
 if optional:after+=singularity_rewards()+span('看不到这项研究','本服需要有增强版的无限奇点压缩器配方和 ME 无限元件。联动未加载时，这个课题不会出现。它属于可选支线，主线毕业仍按 100 项计算。')
 if e['unlocks']:after+=span('解锁的设备','、'.join(machine(x) for x in e['unlocks']))
 if successors[t]:after+=span('会用到本项的后续研究',links(successors[t]))
 summary=E(c['title']); description=stories.get(t)
 if optional:description='把后期常用的七种材料分别制成 ME 无限元件，放入 AE 网络长期供料。'
 if description:description=f'<p class="topic-intro">{fragment(description)}</p>'
 kind='做研究所独立实验' if t in lab_experiments else '到指定机器做实验或生产'
 locations=' → '.join(E(machines[r]) for r in uniq([role,lab]))
 return f'<details class="topic entry" id="{t}" data-stage="{dc}" data-title="{summary}" data-key="{E(t+" "+c["english"]+" "+role+" "+e["recipe"])}"><summary>{image(icons[t],"topicicon")}<span class="summarytext"><strong>{summary}</strong>'+('<small class="badge">第 101 项 · 可选支线</small>' if optional else '')+f'</span><span class="from">{locations}</span></summary><div class="inner">{description or ""}<h4>① {kind}</h4><dl>{step1(t)}</dl><h4>② 在研究所正式开题</h4><dl>{formal}</dl><h4>③ 完成后的解锁</h4><dl>{after}</dl><a class="back" href="#tquery">↑ 回课题检索</a></div></details>'

def bookfacts(k):
 rows=writers[k]; alias=lang.get("hk3gtl.research.process_fact."+k, ""); manual_ps=[plans[r] for r in manual_ids.get(k,[])];blurb=manual.get(k,'在下列设备完成任意一条列出的工艺，等机器实际结算输出。')
 recipes={p['id']:p for p in manual_ps+rows}; groups=''
 def blocks(xs):
    result=[]
    for p in xs:
        fallback=' / '.join(display(v['id']) for v in p.get('item_outputs',[])[:1]+p.get('fluid_outputs',[])[:1]) or flabel[k]
        result.append(prerequisite_recipe(p,fallback))
    return '\n'.join(result)
 if k=='simulation_full_chain':groups=blocks(recipes.values())
 else:
    for role,items in groupby(sorted(recipes.values(),key=lambda p:p['role']),lambda p:p['role']):
        items=list(items); title=machine(role)+' · '+str(len(items))+' 条配方'
        groups+=(f'<details class="srcgroup"><summary>{title}</summary>{blocks(items)}</details>' if len(items)>6 else f'<div class="srcgroup">{blocks(items)}</div>')
 if k=='all_fourteen_wonders':groups='<ol>'+''.join('<li>'+factlink(f'wonder_W{i:02}')+'</li>' for i in range(1,15))+'</ol>'
 usedby=('<p>会用到这项记录的研究：'+links(used[k])+'</p>') if used[k] else ''
 return f'<details class="record entry" id="fact-{k}" data-title="{E(flabel[k])}" data-key="{E(k+" "+alias)}"><summary><span class="summarytext"><strong>{E(flabel[k])}</strong></span></summary><div class="inner"><p>{fragment(blurb)}</p>'+(f'<p>{fragment(extra[k])}</p>' if extra.get(k) else '')+groups+usedby+'</div></details>'
centers=['S01','S02','S03','S04','S05']

def cardrow(a,b):return '<tr><th scope="row">'+a+'</th><td>'+b+'</td></tr>'
def chapter(num,title,body):return f'<section class="guide" id="{num}"><h2>{title}</h2>{body}</section>'
def tot(n):return sum(1 for c in cat.values() if c['lab']==n)
route=' <span aria-hidden="true">→</span> '.join(link(t) for t in ['RN-HED','RN-HSA','RN-LSE','RN-LES','RN-BCE'])

def startup_recipes(*ids):
 return '<div class="start-recipes">'+''.join(prerequisite_recipe(plans[id],'配方') for id in ids)+'</div>'

first=chapter('start','01　从 MAX 做完第一项研究',f'''<p class="lead">先做个人通讯终端并读奥托首信，再做低温采样腔和采集设备。每步所需材料可在下方展开。</p>
<ol class="steps">
<li><b>制作{image("hk3gtl:personal_phone")}个人通讯终端。</b> 在超时空装配线先做触控面板、通信模组和隔离供电模组，再用三件部件总装。把终端放进 LV 或以上的格雷电力设备充电槽，充电后拿在手上右键打开。{startup_recipes('approved_ph01','approved_ph02','approved_ph03','approved_ph04')}</li>
<li><b>阅读奥托的首信。</b> 把任一种 MAX 级电路放进自己的主背包，等来信。用已充电的手机打开「消息中心」，点开「奥托的首信」取得观测资料。负责绑定采集塔的玩家要确认自己收到了观测资料。首信读过即可继续，回复是否合作由你决定。</li>
<li><b>准备探测器与采集塔。</b> 精密组装机做低温采样腔；超时空装配线做差分测量组件，再合成试作型崩坏能探测器和采集塔控制器。探测器用 1 个低温采样腔，采集塔控制器另用 2 个。{startup_recipes('approved_hbv_r01','approved_hbv_r02','approved_hbv_r03','approved_hbv_r04')}</li>
<li><b>运行{machine("I01-1")}。</b> 确认结构成型，控制器绑定的玩家已取得奥托的观测资料，采集塔与研究所同队。把{image("hk3gtl:prototype_honkai_detector")}试作型崩坏能探测器放在物品输入侧，设编程电路 <strong>{plans["approved_hbv_r11"]["circuit"]} 号</strong>。通入 <strong>1,000,000 mB 液态空气</strong>，预留流体输出空间，接玩家电网。以 2,013,265,920 EU/t 运行 600 tick，塔实际产出 100 mB 液态崩坏能后，系统会登记「首次液态采样」和本题的实验凭据。探测器不消耗。</li>
<li><b>到{machine("S01")}正式开题。</b> 搭好研究所并保持供电，打开控制器，选 {link("RN-HED")}。确认已有实验凭据，再支付 20 个人研究点，或从主背包支付 MAX 级电路 ×2、钢板 ×16。研究的基础耗时另计 600 tick。看到「研究已完成」后，就能开始 {link("RN-HSA")}。采样与研究各需约 30 秒，按 20 TPS 计算。</li>
</ol><div class="note"><b>起步五项研究</b><p>{route}</p><span>每项都能点开看设备、前置、投入和编程电路。先取得本题的实验凭据，再用对应研究所正式开题。</span></div>''')
flow=chapter('how','02　读懂终端上的条件',f'''<div class="twocol"><div><h3>什么叫研究完成？</h3><ol><li>检查课题页的<b>正式前置</b>。上游研究必须已结算完成。</li><li>按<b>实验前置、设备、工装和工况</b>生产。大多数研究会在机器实际出料时登记；研究所独立实验、世界泡操作会单独记录。</li><li>带材料或用个人研究点，到<b>指定研究所</b>正式开题。研究所持续供电直到结束；有凭据、能点按钮、已经付款，分别是不同进度。</li></ol></div><div><h3>三种东西别混用</h3><p><b>过程记录</b>：本队做过某项工艺或世界操作的记录；可供多个课题使用。<br><b>独立实验</b>：绑定到具体研究的实验凭据。拿到材料、拥有记录，都不一定已做完本题实验。<br><b>研究点</b>：正式开题的个人支付方式，与团队证据分开。在 {image("hk3gtl:research_point_computer")}MAX 研究点计算机里放入 1 个 MAX 或 HK3GTL 扩展电压的电路。电路档位越高，产点越快，每刻仍按 MAX 功率扣电。在设备持续加载且供电充足时，MAX 电路约每 10 秒产 1 点，HBV 电路约每 8 秒产 1 点，CEV 电路约每 2 秒产 1 点。</p></div></div><h3>哪些课题要点「开始独立实验」？</h3><p>{links(lab_experiments)}。其余课题按各自页面的设备和工艺取得实验凭据，随后直接付款开题。配方里的<strong>不消耗的工装</strong>留在输入侧；如果同一样品在投入和产出两栏都有，做完后到输出仓取回。</p><h3>五阶设施与例外</h3><p>普通研究所在满足课题最低阶数时可开题。研究设施要成型、已绑定并允许工作；奇观另有本队的二审许可条件。研究所本身也可能需要先解锁；请按下列入口查看建造资格。「专用」课题另列。</p><div class="ladder">'''+''.join(f'<div>{machine(s)}<small>{tot(i)} 项 · '+('起步设施' if s not in rolesBy else '由 '+link(rolesBy[s])+' 解锁')+'</small></div>' for i,s in enumerate(centers,1))+f'''</div><p>{link('RN-WCE')} 与 {link('RN-TAA')} 在 {machine('I43')} 验证，正式开题须用 {machine('W13')}，普通五阶研究所不能代办这两项。</p><h3 id="speed">侵蚀研究模块怎么加速？</h3><p>本队完成 {link('RN-ERM')} 后，主手拿着{image("hk3gtl:erosion_research_module")}侵蚀研究模块，在第二至第五阶研究所的研究终端点「装入」，再点「启用」。每台最多装 3 个，每个增加 50% 基础研究速度；无注视度压力、未叠加专属研究母机时，装 1、2、3 个分别为 1.5、2、2.5 倍。模块只加速正式研究，正常扣研究用电，无需额外 QSV 供电。</p><p>有注视度压力时，实际速度会低于上述倍率。专属研究母机加速生效时只计入 1 个侵蚀模块，施加压力前的倍率上限为 3 倍。</p><h3>付款与取回</h3><p>「使用研究点开始研究」扣付款玩家的个人余额。「使用材料开始研究」从玩家主物品栏和快捷栏的 36 格取料。先把材料从 AE 取到身上；带有档位提示的电路可用同档位替代。注视度压力会提高部分材料的报价，具体数量以终端为准。标为返还的样品在实验期间暂存，结束后点击「领取待退材料」，背包留空格再领。如果研究暂停，检查区块是否加载、队伍是否有人在线、研究所有没有停机、功率够不够。</p>''')
trouble=chapter('stuck','03　我卡在哪一步？','<div class="scroll"><table>'+''.join(cardrow(a,b) for a,b in [
 ('终端已做好，怎么没收到奥托首信？','把 MAX 级电路从 AE 取到角色背包，等几秒，再用充过电的终端打开消息中心。首信由 MAX 级电路触发，终端用来读信。'),
 ('采到了液态崩坏能，仍提示缺记录','确认塔的绑定玩家已取得奥托首信里的观测资料，塔与研究所同队，输出仓有空间。按 1.3.24 的配方使用 <b>1 号编程电路</b>；终端中「无需编程电路」是沿用的旧提示。已有样品时，仍需现场重新完成一批。'+link('RN-HED')),
 (machine('I02')+' 跑成了另一项实验','在课题页核对电路号、目标配方、工装和全部物品。同一编号可用于不同原料组合；先只给本次要求的物料，输出后再核对实验记录。例如初始光谱实验为 1 号，起步电路适配为 13 号。'),
 (machine('I32')+' 有材料却不运行，或跑错配方','旧样板或旧自动化别漏配编程电路。'+link('RN-IOP')+'用 <b>'+str(plans[exe['RN-IOP']['recipe']]['circuit'])+' 号</b>。三领域联合分析用 <b>'+str(plans['industrial_three_domain_analysis']['circuit'])+' 号</b>，差异分析用 <b>'+str(plans['industrial_three_domain_difference']['circuit'])+' 号</b>。其他工艺按对应课题或记录条目的编号设置。'),
 ('反应堆跑了很久，仍没有乏燃料记录','先确认输出仓有空位。等机器实际输出正常乏燃料棒，记录才会补上。启用「跟随 Core 耗时倍率」可压缩反应过程，积热也会在更短时间内释放。熔毁停机后，等积热低于上限的 10%，再用工作开关重启。 '+factlink('reactor_spent_rod')),
 ('装了侵蚀研究模块，研究还是慢','确认终端的模块状态为「加速中」，当前工作是正式研究，且研究所有电。<a href="#speed">查看倍率和注视度影响</a>。'),
 ('材料齐，但“开始独立实验”仍灰','先看该课题要求在生产设备上做，还是在研究所内做。如果在研究所做，把消耗品和可返还样件都拿到自己的主背包，选对课题，核对前置研究、三项回收记录或实验顺序。可对照 '+links(['RN-ALE','RN-OPR','RN-ERM','RN-SIR'])+'。'),
 ('找不到第 101 项研究',link('RN-SIR')+'需要增强版的无限奇点压缩器与 ME 无限元件联动。主线毕业可跳过它。'),
 ('实验做完，研究按钮仍是灰的','检查正式前置、研究所阶数与专用设施、队伍、可用工作位和付款方式。例如浓缩燃料的实验和正式研究，前置条件可能不同，请按课题页红色提示逐项完成。 '+link('RN-CFR')),
 ('产物做过，但研究仍提示缺记录','在<a href="#facts">记录来源</a>里搜索游戏提示的中文名称，按所列机器和配方再跑一次。AE 下单可以用，但要确认机器属于同一研究队，并且确实完成了正确配方。回收和世界泡还要核对目标与批次。'),
 ('已经搭好结构、做出控制器，为什么不算？','工程证明来自实际生产。'+factlink('all_fourteen_wonders')+'列出前十四座奇观各自的工程配方。需要每种运行一次。'),
 ('缺三领域，怎么查？','分别检查液态采样、模拟世界泡构筑、虚数观测，还要在研究证据分析设备完成相应分析；三批来源不能相同。 '+factlink('three_domains')),
 ('研究系统被服主关闭','先确认服务器启用研究系统。本教程的门槛和开题流程按研究系统开启编写；关闭后无需逐题付款解锁，五阶研究所会从 JEI 隐藏。')])+'</table></div>')

def shellbook():
 ts=''.join(f'<section class="tier" id="tier-{i}" data-stage="{i}"><h3>第{ZH[i]}阶〈{E(machines[centers[i-1]])}〉 <small>{tot(i)} 项</small></h3>'+'\n'.join(topic(k) for k,c in cat.items() if c['lab']==i)+'</section>' for i in range(1,6))
 fs='\n'.join(bookfacts(k) for k in facts)
 styles=Path(__file__).with_name('style.css').read_text(encoding='utf-8-sig')+'\n'.join(f'.{k}{{background-image:url(data:image/png;base64,{v})}}' for k,v in art.items())
 search=Path(__file__).with_name('search.js').read_text(encoding='utf-8-sig')
 stages=''.join(f'<option value="{i}">第{ZH[i]}阶</option>' for i in range(1,6))
 return f'''<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="light"><title>HK3GTL {version}｜官方研究系统教程</title><style>{styles}</style></head>
<body><header id="top"><div class="mast"><span>HK3GTL　/　玩家手册</span><span>正式版 {version}</span></div><h1>研究怎么做？</h1><p>查研究名，就能知道先解锁什么、去哪台机器、放什么材料、怎样确定完成。</p><div class="stats"><span><b>{len(cat)-1}</b> 项主线</span><span><b>1</b> 项联动支线</span><span><b>{len(facts)}</b> 条记录来源</span></div></header>
<nav aria-label="目录"><div><a href="#lookup">查研究</a><a href="#start">第一次开题</a><a href="#how">研究终端</a><a href="#stuck">卡点排查</a><a href="#facts">查缺失记录</a><a href="#RN-SIR">第 101 项研究</a></div></nav>
<main><section class="quick" aria-label="快捷入口"><div><form id="quick-search" action="#lookup"><label for="qhead">直接查要做的研究</label><div class="search-line"><input id="qhead" type="search" placeholder="例如：崩坏能识别、介质损耗优化"><button type="submit">查研究</button></div></form><p><a href="#start">刚到 MAX，从个人通讯终端开始</a><br><a href="#facts">游戏提示缺记录，按记录名查</a></p></div><aside class="highlight"><small>1.3.24 新增 · 第 101 项</small><a href="#RN-SIR"><strong>奇点物质复制</strong></a><p>先完成{link('RN-CQS')}。拿 QCV 机械方块和纸到二阶研究所做实验，正式研究后可制作 7 种 ME 无限元件。联动支线，主线毕业可跳过。</p></aside></section>
{first}{flow}{trouble}
<section id="lookup" class="guide"><h2>04　按课题查做法</h2><p>每项课题分三部分：先取得实验凭据，再付款正式研究，最后看解锁的配方和设备。「配方基础条件」是单批配方的用电和时间，「正式研究基础条件」是研究所另算的时间与电力。按你服务器的实际设置和游戏界面确认最终用时。</p><div class="controls"><label>课题名、设备或物料<input id="tquery" type="search" placeholder="例如：浓缩燃料、光谱分析、研究所、魂钢"></label><label>最低研究所阶数<select id="stage"><option value="">全部阶数</option>{stages}</select></label><output id="tcount" aria-live="polite">{len(cat)} 项</output></div>{ts}</section>
<section id="facts" class="guide"><h2>05　按缺失记录查来源</h2><p>用游戏提示里的中文名称搜索。先看第一段要做的事，再展开对应配方查看输入、产物、电路和供电。注明需要同一批次或不同目标时，按条目的顺序操作。</p><div class="controls"><label>记录名、设备或工艺<input id="fquery" type="search" placeholder="例如：首次液态采样、三领域、节电生产"></label><output id="fcount" aria-live="polite">{len(facts)} 项</output></div>{fs}</section>
<footer><b>版本依据</b><p>HK3GTL-{version}.jar。研究条件、配方和数字以正式交付包为准。页面内置图标，可离线搜索。</p><p class="hash">JAR SHA-256　{sha}</p><a href="#top">↑ 返回页首</a></footer></main><script>{search}</script></body></html>'''
if __name__=='__main__':
 page=shellbook().replace('凌虛晴','■■■').replace('凌虚晴','■■■')
 args.output.parent.mkdir(parents=True,exist_ok=True)
 args.output.write_text(page,encoding='utf-8')
 print(args.output.resolve(),len(page.encode()),len(cat),len(facts),len(art))
