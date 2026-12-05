from pathlib import Path
import subprocess,os,zipfile,yaml
P=Path('enchant_checker_20261126');C=P/'classes';A=P/'after'
(C/'plugin.yml').write_text(yaml.safe_dump({'name':'BMSEnchantCheck','version':'1.0.0','main':'bms.enchantcheck.BMSEnchantCheck','api-version':'26.2','depend':['AdvancedEnchantments','LivingNPC'],'commands':{'engui':{'aliases':['enchantgui'],'description':'Check an item for compatible custom enchantments'},'bmsenchantnpc':{'description':'Internal console-only NPC entry'},'bmsenchantaudit':{'description':'Check enchantment inspector integration','permission':'bmsenchants.admin'}},'permissions':{'bmsenchants.gui':{'description':'Open the enchantment checker remotely','default':False},'bmsenchants.admin':{'description':'Audit the enchantment checker','default':'op'}}},sort_keys=False))
(C/'config.yml').write_text('npc-id: enchantments\n')
libs=list(Path('test_server/libraries').rglob('*.jar'))+[Path('ae_inspect_20261126/AdvancedEnchantments.jar')]
r=subprocess.run(['C:/Program Files/Java/jdk-25.0.2/bin/javac.exe','-proc:none','-encoding','UTF-8','-cp',os.pathsep.join(map(str,libs)),'-d',str(C)]+[str(P/x) for x in ['CheckRules.java','CheckRulesTest.java','BMSEnchantCheck.java']],capture_output=True,text=True);print(r.stderr);assert r.returncode==0
r=subprocess.run(['C:/Program Files/Java/jdk-25.0.2/bin/java.exe','-cp',str(C),'bms.enchantcheck.CheckRulesTest'],capture_output=True,text=True);print(r.stdout,r.stderr);assert r.returncode==0
f=A/'plugins/BMSEnchantCheck-1.0.0.jar';f.parent.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(f,'w',zipfile.ZIP_DEFLATED) as z:
 for x in C.rglob('*'):
  if x.is_file() and x.name!='CheckRulesTest.class':z.write(x,x.relative_to(C).as_posix())
print('Built',f,f.stat().st_size)
