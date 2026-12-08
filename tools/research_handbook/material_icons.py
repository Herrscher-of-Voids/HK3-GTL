from pathlib import Path
from io import BytesIO
from zipfile import ZipFile
import json
import re
from PIL import Image

def first(pattern,roots):
 for root in roots:
  path=next(root.glob(pattern),None)
  if path:return ZipFile(path)

home=Path.home()
gt=first('*/gtceu-1.20.1-1.4.4.jar',[home/'.gradle/caches/modules-2/files-2.1/com.gregtechceu.gtceu/gtceu-1.20.1/1.4.4'])
core=first('gtlcore-1.2.3.3-fix4.jar',[Path(__file__).resolve().parents[2]/'libs',home/'.codex/builds/HK3GTL-1.3.12-20261127-111219Z/source/libs'])
vanilla=first('*client.jar',[home/'AppData/Roaming/PrismLauncher/libraries/com/mojang/minecraft/1.20.1'])
repo_libs=Path(__file__).resolve().parents[2]/'libs'
extras=[first(pattern,[repo_libs]) for pattern in ('gtladditions-*.jar','GTL-Enhancedcore-5.2.6.jar','ExtendedAE-*.jar')]
archives=[z for z in (gt,core,*extras,vanilla) if z]
translations={}
for z in archives:
 for path in z.namelist():
  if path.startswith('assets/') and path.endswith('/lang/zh_cn.json'):
   translations.update(json.loads(z.read(path)))

def named(key):
 ns,stem=key.split(':',1)
 for prefix in ('item','block','fluid','material','fluid_type','tag.item'):
  if label:=translations.get(f'{prefix}.{ns}.{stem}'):
   return re.sub('§.', '', label)
 for prefix,suffix in [('fine_', '_wire'), ('', '_nanoswarm'), ('', '_block'), ('', '_foil'), ('', '_dust'), ('', '_plate')]:
  if stem.startswith(prefix) and stem.endswith(suffix):
   material=stem[len(prefix):-len(suffix)]
   if label:=translations.get(f'material.{ns}.{material}'):
    return label+{'_wire':'细线','_block':'块','_foil':'箔','_dust':'粉','_plate':'板','_nanoswarm':'纳米蜂群'}[suffix]

materials={'graphene':('shiny',0x808080,0x3d3838),'platinum':('shiny',0xfff4ba,0x8d8d71),'sodium_hydroxide':('dull',0xf5feff,0xa4ebf1),'silicon_dioxide':('quartz',0xf2f2f2,0xb2c4c7),'fullerene':('dull',8831672,8831672),'lanthanum_embedded_fullerene':('dull',9552128,9552128),'fullerene_polymer_matrix_pulp':('dull',2302494,2302494),'carbon_nanotubes':('dull',0,0),'steel':('metallic',0xa7a7a7,0x121c37),'naquadah_alloy':('metallic',0x323232,0x301131),'neutronium':('metallic',0xffffff,0),'tritanium':('metallic',0xc35769,0x210840),'tungsten_steel':('metallic',0x687ece,0x03192f)}
def read_image(archive,path):return Image.open(BytesIO(archive.read(path))).convert('RGBA')
def picture(id):
 ns,stem=id.lstrip('#').split(':',1) if ':' in id else ('hk3gtl',id)
 path=f'assets/{ns}/textures/item/{stem}.png'
 for z in archives:
  if path in z.NameToInfo:return read_image(z,path)
 if id.startswith('forge:plates/'):
  name,form=id.split('/')[-1],'plate'
 elif id.startswith('gtceu:') and '_' in id:
  name,form=id.split(':')[1].rsplit('_',1)
 else:return
 if not gt or name not in materials or form not in ('foil','plate','dust'):return
 style,primary,secondary=materials[name];result=Image.new('RGBA',(32,32));found=False
 for suffix,colour in [('',primary),('_secondary',secondary),('_overlay',0xffffff)]:
  for typ in (style,'dull'):
   path=f'assets/gtceu/textures/item/material_sets/{typ}/{form}{suffix}.png'
   if path not in gt.NameToInfo:continue
   im=read_image(gt,path);im=im.crop((0,0,im.width,im.width)).resize((32,32),Image.Resampling.NEAREST);ch=im.split();rgb=[ch[i].point(lambda v,f=(colour>>(16-8*i))&255:v*f//255) for i in range(3)];result.alpha_composite(Image.merge('RGBA',(*rgb,ch[3])));found=True;break
 if found:return result
