from pathlib import Path
import subprocess,os,yaml,zipfile
P=Path('advanced_enchant_preview_20261126');C=P/'classes';C.mkdir(exist_ok=True);A=P/'after'
name='BMS_Advanced_Enhancement_Plugin_Checker'
(C/'plugin.yml').write_text(yaml.safe_dump({'name':name,'version':'2.0.0','main':'bms.enchantcheck.BMSAdvancedEnhancementPluginChecker','description':'BMS Advanced Enhancement Plugin Checker — vanilla/custom catalogue and safe build previews','api-version':'26.2','depend':['AdvancedEnchantments','LivingNPC'],'commands':{'engui':{'aliases':['enchantgui'],'description':'Browse enchantments and preview item builds'},'bmsenchantnpc':{'description':'Internal console-only NPC entry'},'bmsenchantaudit':{'description':'Audit enchantment preview rules and item safety','permission':'bmsenchants.admin'}},'permissions':{'bmsenchants.gui':{'description':'Open enchantment menus remotely','default':False},'bmsenchants.admin':{'description':'Audit the enchantment menus','default':'op'}}},sort_keys=False,allow_unicode=True),encoding='utf-8')
(C/'config.yml').write_text('display-name: BMS Advanced Enhancement Plugin Checker\nnpc-id: enchantments\naudit-world: spawn\n')
libs=list(Path('test_server/libraries').rglob('*.jar'))+[Path('ae_inspect_20261126/AdvancedEnchantments.jar')]
r=subprocess.run(['C:/Program Files/Java/jdk-25.0.2/bin/javac.exe','-proc:none','-encoding','UTF-8','-cp',os.pathsep.join(map(str,libs)),'-d',str(C)]+[str(f) for f in P.glob('*.java')],capture_output=True,text=True);print(r.stderr);assert r.returncode==0
for test in ['CheckRulesTest','PreviewPlanTest']:
 r=subprocess.run(['C:/Program Files/Java/jdk-25.0.2/bin/java.exe','-cp',str(C),'bms.enchantcheck.'+test],capture_output=True,text=True);print(r.stdout,r.stderr);assert r.returncode==0
f=A/'plugins/BMS Advanced Enhancement Plugin Checker.jar';f.parent.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(f,'w',zipfile.ZIP_DEFLATED) as z:
 for x in C.rglob('*'):
  if x.is_file() and not x.name.endswith('Test.class'):z.write(x,x.relative_to(C).as_posix())
print('Built',f,f.stat().st_size)
