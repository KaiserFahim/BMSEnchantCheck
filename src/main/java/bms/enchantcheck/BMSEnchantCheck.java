package bms.enchantcheck;

import java.io.File;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import net.advancedplugins.ae.api.AEAPI;
import net.advancedplugins.ae.enchanthandler.enchantments.AdvancedEnchantment;
import net.advancedplugins.ae.utils.nbt.NBTapi;
import net.advancedplugins.ae.impl.utils.VanillaEnchants;

/** Read-only AE inspector. The real item is owned by escrow, never by a preview slot. */
public final class BMSEnchantCheck extends JavaPlugin implements Listener,CommandExecutor {
  static final int INPUT=10,PAGE_SIZE=27;
  final Map<UUID,Session> sessions=new HashMap<>();
  final Map<UUID,Long> opened=new HashMap<>();
  static final class Session implements InventoryHolder {
    Inventory inventory; final UUID owner; final CheckRules.Escrow<ItemStack> input=new CheckRules.Escrow<>();
    int page,filter; List<Result> results=List.of();
    Session(UUID id){owner=id;inventory=Bukkit.createInventory(this,54,"BMS Enchantment Checker");}
    public Inventory getInventory(){return inventory;}
  }
  record Result(String id,AdvancedEnchantment enchant,int level,List<String> blockers,List<String> notes){
    boolean available(){return blockers.isEmpty();}
  }
  public void onEnable(){
    saveDefaultConfig();getCommand("engui").setExecutor(this);getCommand("bmsenchantnpc").setExecutor(this);getCommand("bmsenchantaudit").setExecutor(this);
    Bukkit.getPluginManager().registerEvents(this,this);
    getLogger().info("Read-only enchant checker enabled; /engui and /enchantgui require bmsenchants.gui; NPC route is console-only.");
  }
  public void onDisable(){for(UUID id:new ArrayList<>(sessions.keySet())){Player p=Bukkit.getPlayer(id);if(p!=null){p.closeInventory();release(p);} }sessions.clear();}
  YamlConfiguration aeConfig(){return YamlConfiguration.loadConfiguration(new File(getDataFolder().getParentFile(),"AdvancedEnchantments/config.yml"));}
  YamlConfiguration npcConfig(){return YamlConfiguration.loadConfiguration(new File(getDataFolder().getParentFile(),"LivingNPC/characters/"+getConfig().getString("npc-id","enchantments")+"/character.yml"));}
  boolean nearNpc(Player p){
    var c=npcConfig();World w=Bukkit.getWorld(c.getString("world","spawn"));
    return w!=null&&p.getWorld().equals(w)&&p.getLocation().distanceSquared(new Location(w,c.getDouble("x"),c.getDouble("y"),c.getDouble("z")))<=36;
  }
  public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
    String name=command.getName();
    if(name.equals("bmsenchantaudit")){
      if(!sender.hasPermission("bmsenchants.admin"))return true;
      if(args.length>0&&args[0].equals("reload")){reloadConfig();sender.sendMessage("Checker configuration reloaded.");return true;}
      audit(sender);return true;
    }
    if(name.equals("bmsenchantnpc")){
      // A player cannot bypass the rank permission by typing the NPC command.
      if(!(sender instanceof ConsoleCommandSender)||args.length!=1)return true;
      Player p=Bukkit.getPlayerExact(args[0]);if(p!=null&&nearNpc(p))open(p);return true;
    }
    if(!(sender instanceof Player p)){sender.sendMessage("Use this command in game.");return true;}
    if(!p.hasPermission("bmsenchants.gui")){p.sendMessage("§eVisit the Enchantment Checker NPC to inspect an item for free. §7Remote access requires your rank's permission.");return true;}
    open(p);return true;
  }
  void open(Player p){
    long now=System.currentTimeMillis();if(now-opened.getOrDefault(p.getUniqueId(),0L)<700)return;opened.put(p.getUniqueId(),now);
    if(p.getItemOnCursor()!=null&&!p.getItemOnCursor().getType().isAir()){p.sendMessage("§ePut the item on your cursor back into your inventory first.");return;}
    p.closeInventory();release(p);Session s=new Session(p.getUniqueId());sessions.put(p.getUniqueId(),s);render(p,s);p.openInventory(s.inventory);
  }
  static String color(String t){return ChatColor.translateAlternateColorCodes('&',Objects.toString(t,""));}
  static String plain(String t){return ChatColor.stripColor(color(t));}
  static ItemStack icon(Material material,String name,List<String> lore){
    ItemStack i=new ItemStack(material);ItemMeta m=i.getItemMeta();m.setDisplayName(color(name));m.setLore(lore.stream().map(BMSEnchantCheck::color).toList());i.setItemMeta(m);return i;
  }
  int permissionLimit(Player p){if(p.isOp())return 0;for(int i=30;i>0;i--)if(p.hasPermission("ae.limit."+i))return i;return 0;}
  static ItemStack analysisCopy(ItemStack original){
    ItemStack copy=original.clone();ItemMeta meta=copy.getItemMeta();
    // AE 9.24.15's legacy lore reader assumes a non-null lore list. Never change the escrow item.
    if(meta!=null&&!meta.hasLore()){meta.setLore(List.of("§0"));copy.setItemMeta(meta);}return copy;
  }
  CheckRules.Capacity capacity(Player p,ItemStack item,YamlConfiguration cfg){
    return CheckRules.capacity(cfg.getBoolean("slots.enabled",true),NBTapi.getEnchantments(item).size(),NBTapi.getFreeSlots(item),permissionLimit(p));
  }
  String itemRestriction(ItemStack item,YamlConfiguration cfg){
    if(!cfg.getBoolean("enchantLimitation.enabled",true))return null;
    String needle=color(cfg.getString("enchantLimitation.lore","&c&lUnmodifiable"));
    if(!needle.isEmpty()&&item.hasItemMeta()&&item.getItemMeta().hasLore()&&item.getItemMeta().getLore().stream().anyMatch(l->l.contains(needle)))return "This item is marked Unmodifiable.";
    String tag=cfg.getString("enchantLimitation.NBT-tag","");
    if(!tag.isBlank()&&NBTapi.containsExternal(tag,item))return "This item has an enchantment protection tag.";
    return null;
  }
  List<Result> inspect(Player p,ItemStack item,YamlConfiguration config){
    Map<String,Integer> applied=AEAPI.getEnchantmentsOnItem(item);CheckRules.Capacity cap=capacity(p,item,config);
    String restricted=itemRestriction(item,config);List<Result> result=new ArrayList<>();
    for(String id:AEAPI.getAllEnchantments()){
      AdvancedEnchantment e=AEAPI.getEnchantmentInstance(id);
      if(e==null||!e.isEnabled()||!AEAPI.isApplicable(item.getType(),id))continue;
      int current=applied.getOrDefault(id,0);List<String> blockers=new ArrayList<>(),notes=new ArrayList<>();
      if(restricted!=null)blockers.add(restricted);
      if(current>0){
        if(current>=e.getHighestLevel())blockers.add("Already at maximum level.");
        else if(!config.getBoolean("combining.upgrade",true))blockers.add("Applying a higher book level is disabled.");
        else notes.add("Upgrade possible: level "+current+" to "+e.getHighestLevel()+".");
      }
      for(String old:applied.keySet()){
        if(old.equals(id))continue;AdvancedEnchantment existing=AEAPI.getEnchantmentInstance(old);
        if(existing!=null&&(e.isBlacklisted(existing)||existing.isBlacklisted(e)||existing.getRemovedEnchants().contains(id)))blockers.add("Conflicts with "+existing.getDisplayNoColor()+".");
      }
      for(var vanilla:item.getEnchantments().keySet())if(e.isBlacklisted(vanilla))blockers.add("Conflicts with "+vanilla.getKey().getKey().replace('_',' ')+".");
      for(var req:e.getRequiredEnchants().entrySet()){
        int found=applied.getOrDefault(req.getKey(),0);
        if(found==0){var vanilla=VanillaEnchants.displayNameToEnchant(req.getKey(),false);if(vanilla!=null)found=item.getEnchantmentLevel(vanilla);}
        if(CheckRules.needsLevel(found,req.getValue()))blockers.add("Requires "+req.getKey()+(req.getValue()>0?" level "+req.getValue():"")+".");
      }
      boolean replaces=e.getRemovedEnchants().stream().anyMatch(applied::containsKey);
      if(!CheckRules.hasSpace(cap,current>0,replaces))blockers.add("No free custom enchantment slots.");
      for(String removed:e.getRemovedEnchants())if(applied.containsKey(removed))notes.add("Replaces "+removed+" when applied.");
      if(e.getDisabledWorlds().contains(p.getWorld().getName())||config.getStringList("disable-enchants."+p.getWorld().getName()).contains(id))notes.add("Effect disabled in your current world.");
      if(e.isNewOnly())notes.add("Configured as new-only by AdvancedEnchantments.");
      result.add(new Result(id,e,current,blockers,notes));
    }
    result.sort(Comparator.comparing((Result r)->!r.available()).thenComparing(r->r.enchant().getDisplayNoColor(),String.CASE_INSENSITIVE_ORDER));return result;
  }
  void wrap(List<String> lines,String text,String prefix){
    for(String part:plain(text).split("\\n|\\|")){
      StringBuilder line=new StringBuilder();for(String word:part.split("\\s+")){
        if(line.length()+word.length()>43&&line.length()>0){lines.add(prefix+line);line.setLength(0);}if(line.length()>0)line.append(' ');line.append(word);
      }if(line.length()>0)lines.add(prefix+line);
    }
  }
  void render(Player p,Session s){
    Inventory inv=s.inventory;inv.clear();ItemStack filler=icon(Material.GRAY_STAINED_GLASS_PANE," ",List.of());for(int i=0;i<54;i++)inv.setItem(i,filler);
    String[] filters={"All compatible","Available / upgrades","Already applied","Blocked / maxed"};
    for(int i=0;i<4;i++)inv.setItem(i+1,icon(i==s.filter?Material.LIME_STAINED_GLASS_PANE:Material.PAPER,(i==s.filter?"&a&l":"&7")+filters[i],List.of("&7Click to filter the results.")));
    inv.setItem(8,icon(Material.BOOK,"&bHow to check an item",List.of("&7Click a sword, armour piece or tool","&7in your inventory to place one here.","&7Click the input item to take it back.","&7Preview only: no costs or enchanting.")));
    inv.setItem(49,icon(Material.BARRIER,"&cReturn item & close",List.of("&7Your item is returned automatically.")));
    ItemStack item=s.input.peek();
    if(item==null){inv.setItem(INPUT,icon(Material.LIGHT_BLUE_STAINED_GLASS_PANE,"&b&lItem slot",List.of("&7Click an item in your inventory below.","&7One item will be placed in this slot.")));inv.setItem(13,icon(Material.SPYGLASS,"&bPlace an item to inspect",List.of("&7Compatible server enchants appear below.")));s.results=List.of();return;}
    inv.setItem(INPUT,item.clone());item=analysisCopy(item);YamlConfiguration cfg=aeConfig();CheckRules.Capacity cap=capacity(p,item,cfg);s.results=inspect(p,item,cfg);
    List<String> summary=new ArrayList<>(List.of("&7Custom enchants applied: &f"+cap.used(),"&7Custom slot limit: &f"+(cap.limited()?cap.total():"Unlimited"),"&7Slots remaining: &f"+(cap.limited()?cap.free():"Unlimited"),"&7Server base slots: &f"+cfg.getInt("slots.max",9),"&7Slot-increaser ceiling: &f"+cfg.getInt("slots.max-increase-of-slots",13)));
    if(permissionLimit(p)>0)summary.add("&eYour ae.limit."+permissionLimit(p)+" permission sets this limit.");
    summary.addAll(List.of(" ","&7Compatible enchantments: &f"+s.results.size(),"&7Green: available / upgrade","&7Red: conflict, requirement or full slots","&8Vanilla enchants do not use custom slots."));
    inv.setItem(13,icon(Material.ANVIL,"&b&lItem enchantment summary",summary));
    inv.setItem(15,icon(Material.ENCHANTING_TABLE,"&eWhat can I do with this item?",List.of("&7Use compatible AE books to add enchants.","&7Higher-level books may upgrade enchants.","&7Slot upgrades may allow more enchants.","&7Check each book for success/destroy rates.","&7This menu never applies books or upgrades.","&8Other plugins can impose extra restrictions.")));
    List<Result> filtered=s.results.stream().filter(r->s.filter==0||s.filter==1&&r.available()||s.filter==2&&r.level()>0||s.filter==3&&!r.available()).toList();
    int pages=Math.max(1,(filtered.size()+PAGE_SIZE-1)/PAGE_SIZE);s.page=Math.min(s.page,pages-1);
    for(int i=0;i<PAGE_SIZE&&s.page*PAGE_SIZE+i<filtered.size();i++){
      Result r=filtered.get(s.page*PAGE_SIZE+i);AdvancedEnchantment e=r.enchant();
      List<String> lore=new ArrayList<>(List.of("&7Rarity: &f"+plain(e.getGroup().getDisplayName()),"&7Maximum level: &f"+e.getHighestLevel(),"&7On this item: &f"+(r.level()==0?"Not applied":r.level()),"&7Applies to: &f"+e.getAppliesTo()," "));
      wrap(lore,e.getDescription(),"&7");lore.add(" ");
      if(r.available())lore.add(r.level()>0?"&aUpgrade available":"&aCan be added with a compatible book");
      for(String reason:r.blockers())wrap(lore,reason,"&c");for(String note:r.notes())wrap(lore,note,"&e");
      lore.add("&8Information only — click does not enchant.");
      inv.setItem(18+i,icon(r.available()?Material.ENCHANTED_BOOK:Material.BOOK,(r.available()?"&a":"&c")+e.getDisplayNoColor(),lore));
    }
    inv.setItem(45,icon(Material.ARROW,"&bPrevious page",List.of("&7Page "+(s.page+1)+" / "+pages)));
    inv.setItem(53,icon(Material.ARROW,"&bNext page",List.of("&7Page "+(s.page+1)+" / "+pages)));
    if(filtered.isEmpty())inv.setItem(31,icon(Material.PAPER,"&eNo matching enchantments",List.of("&7Try another filter or a different item.")));
  }
  void giveBack(Player p,Session s){
    ItemStack item=s.input.take();if(item==null)return;
    var extra=p.getInventory().addItem(item);for(ItemStack left:extra.values())p.getWorld().dropItemNaturally(p.getLocation(),left);
    if(!extra.isEmpty())p.sendMessage("§eYour inventory is full. Your checked item was dropped at your feet.");
  }
  void release(Player p){Session s=sessions.remove(p.getUniqueId());if(s!=null)giveBack(p,s);}
  @EventHandler(priority=EventPriority.LOWEST) public void click(InventoryClickEvent e){
    if(!(e.getView().getTopInventory().getHolder() instanceof Session s))return;
    e.setCancelled(true);
    if(!(e.getWhoClicked() instanceof Player p)||!s.owner.equals(p.getUniqueId())||sessions.get(p.getUniqueId())!=s)return;
    if(!Set.of(ClickType.LEFT,ClickType.RIGHT,ClickType.SHIFT_LEFT,ClickType.SHIFT_RIGHT).contains(e.getClick()))return;
    try{
      int slot=e.getRawSlot();
      if(slot>=54&&e.getClickedInventory()==p.getInventory()){
        if(s.input.peek()!=null){p.sendMessage("§eTake back the current input item first.");return;}
        ItemStack original=e.getCurrentItem();if(original==null||original.getType().isAir())return;
        ItemStack one=original.clone();one.setAmount(1);s.input.put(one);
        ItemStack rest=original.clone();rest.setAmount(original.getAmount()-1);e.setCurrentItem(rest.getAmount()==0?null:rest);s.page=0;
      }else if(slot==INPUT){giveBack(p,s);s.page=0;}
      else if(slot==49){Bukkit.getScheduler().runTask(this,()->p.closeInventory());return;}
      else if(slot>=1&&slot<=4){s.filter=slot-1;s.page=0;}
      else if(slot==45)s.page=Math.max(0,s.page-1);
      else if(slot==53)s.page++;
      else return;
      render(p,s);
    }catch(Exception ex){getLogger().severe("Checker failure; returning item to "+p.getName()+": "+ex);Bukkit.getScheduler().runTask(this,()->{p.closeInventory();release(p);});}
  }
  @EventHandler(priority=EventPriority.HIGHEST) public void preventOtherActions(InventoryClickEvent e){if(e.getView().getTopInventory().getHolder() instanceof Session)e.setCancelled(true);}
  @EventHandler(priority=EventPriority.LOWEST) public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Session)e.setCancelled(true);}
  @EventHandler public void close(InventoryCloseEvent e){if(e.getInventory().getHolder() instanceof Session s&&e.getPlayer() instanceof Player p&&sessions.get(p.getUniqueId())==s)release(p);}
  @EventHandler public void quit(PlayerQuitEvent e){release(e.getPlayer());opened.remove(e.getPlayer().getUniqueId());}
  @EventHandler(priority=EventPriority.HIGHEST) public void death(PlayerDeathEvent e){
    Player p=e.getEntity();Session s=sessions.remove(p.getUniqueId());if(s==null)return;
    if(e.getKeepInventory())giveBack(p,s);else{ItemStack item=s.input.take();if(item!=null)e.getDrops().add(item);}
  }
  void audit(CommandSender sender){
    try{
      ItemStack sword=new ItemStack(Material.DIAMOND_SWORD);byte[] before=sword.serializeAsBytes();
      var cfg=aeConfig();int count=0,helmetOnly=0;for(String id:AEAPI.getAllEnchantments()){
        var e=AEAPI.getEnchantmentInstance(id);if(e!=null&&e.isEnabled()&&AEAPI.isApplicable(sword.getType(),id))count++;
        if(e!=null&&e.isEnabled()&&AEAPI.isApplicable(Material.DIAMOND_HELMET,id)&&!AEAPI.isApplicable(sword.getType(),id))helmetOnly++;
      }
      int base=NBTapi.getFreeSlots(analysisCopy(sword));ItemStack orb=AEAPI.applyOrb(analysisCopy(sword),13);int orbLimit=AEAPI.getTotalSlots(orb);
      if(!Arrays.equals(before,sword.serializeAsBytes())||base!=cfg.getInt("slots.max",9)||orbLimit!=13||count==0||helmetOnly==0)throw new IllegalStateException("Synthetic AE checks failed");
      sender.sendMessage("CHECKER AUDIT PASS: swordCompatible="+count+" helmetOnlyExcluded="+helmetOnly+" defaultSlots="+base+" orbSlots="+orbLimit+" originalUnchanged=true");
      Player viewer=Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
      if(viewer!=null){
        for(Material mat:List.of(Material.DIAMOND_SWORD,Material.DIAMOND_HELMET,Material.DIAMOND_PICKAXE)){
          ItemStack sample=new ItemStack(mat);byte[] original=sample.serializeAsBytes();Session s=new Session(viewer.getUniqueId());s.input.put(sample);
          for(int filter=0;filter<4;filter++){s.filter=filter;render(viewer,s);s.page=1;render(viewer,s);}
          if(!Arrays.equals(original,s.input.take().serializeAsBytes())||s.input.take()!=null)throw new IllegalStateException("Preview changed or duplicated input");
          sender.sendMessage("GUI SYNTHETIC PASS: "+mat+" filters=4 pagination=true inputPreserved=true noPlayerItemsUsed=true");
        }
      }
      var remote=Bukkit.getPluginCommand("engui");var alias=Bukkit.getPluginCommand("enchantgui");
      if(remote==null||alias==null||remote.getPlugin()!=this||alias.getPlugin()!=this)throw new IllegalStateException("Remote command conflict");
      sender.sendMessage("Remote permission=bmsenchants.gui; NPC command consoleOnly=true; sessions="+sessions.size());
    }catch(Exception ex){getLogger().severe("Checker audit failed: "+ex);sender.sendMessage("CHECKER AUDIT FAILED: "+ex);}
  }
}
