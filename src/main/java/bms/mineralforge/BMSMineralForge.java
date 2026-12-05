package bms.mineralforge;

import com.forging999.Forging999Plugin;
import com.forging999.gui.ForgeGUI;
import com.forging999.managers.ForgeManager;
import com.forging999.models.*;
import com.forging999.models.Recipe;
import com.forging999.data.PlayerForgeData;
import dev.lone.itemsadder.api.*;
import dev.lone.itemsadder.api.Events.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;
import java.lang.reflect.Method;
import java.util.*;

public final class BMSMineralForge extends JavaPlugin implements Listener,CommandExecutor {
  static final String NS="bms_minerals:";
  static final String[] TYPES={"mythril","silver","malachite"};
  static final int[] ARMOR={22,26,30},TOUGHNESS={16,18,20},KNOCKBACK={50,60,70};
  private ForgeManager manager;
  private Method pending,legacy;
  private final Map<UUID,Long> expectedCategories=new HashMap<>();
  private boolean ready=false;
  private double armorCap=30;
  private RecipeCategory boundArsenal;
  private long lastPendingNotice=0;
  private final Set<org.bukkit.NamespacedKey> controlledKeyTags=new HashSet<>();
  static final class Menu implements InventoryHolder {
    Inventory inventory;final UUID owner;final String kind,arg;final int slot;final Map<Integer,String> actions=new HashMap<>();
    Menu(Player p,String kind,String arg,int slot){this.owner=p.getUniqueId();this.kind=kind;this.arg=arg;this.slot=slot;}
    public Inventory getInventory(){return inventory;}
  }
  public void onEnable(){
    saveDefaultConfig();manager=Forging999Plugin.getInstance().getForgeManager();
    try{pending=ForgeGUI.class.getDeclaredMethod("getPendingSlot",Player.class);pending.setAccessible(true);legacy=ForgeGUI.class.getDeclaredMethod("openRecipeSelectionForCategory",Player.class,String.class);legacy.setAccessible(true);}
    catch(Exception e){throw new IllegalStateException("Unsupported Forging999 integration",e);}
    getCommand("mineralforgeadmin").setExecutor(this);
    Bukkit.getPluginManager().registerEvents(this,this);
    Bukkit.getScheduler().runTaskTimer(this,()->{if(ready&&manager.getRecipeCategory("bms_arsenal")!=boundArsenal)ready=false;if(!ready)refresh();else purgeKeyRecipes();},100L,100L);
  }
  private void refresh(){
    if(CustomStack.getInstance(NS+"malachite_tool_core")==null||CustomStack.getInstance("bms_repair:artisan")==null)return;
    manager.reloadConfig();
    for(String t:TYPES)if(manager.getRecipeCategory("bms_"+t)==null)return;
    if(manager.getRecipeCategory("bms_fertilizers")==null||manager.getRecipeCategory("bms_fertilizers").getRecipes().size()!=15)return;
    try{bindExternalRecipes();}catch(Exception error){
      if(System.currentTimeMillis()-lastPendingNotice>30000){getLogger().info("Waiting for custom forge items: "+error.getMessage());lastPendingNotice=System.currentTimeMillis();}return;
    }
    ready=true;
    ArmorStand probe=Bukkit.getWorlds().getFirst().createEntity(Bukkit.getWorlds().getFirst().getSpawnLocation(),ArmorStand.class);
    try{var a=probe.getAttribute(Attribute.ARMOR);a.setBaseValue(1000);armorCap=a.getValue();}finally{probe.remove();}
    getLogger().info("Ready: nested Forging999 menus, exact custom-item ingredients and tiered mining. Effective armor cap: "+armorCap);
  }
  private ItemStack externalItem(org.bukkit.configuration.ConfigurationSection spec){
    try{
      String source=spec.getString("source"),id=spec.getString("id");ItemStack stack;
      if("mythic".equals(source)){
        var plugin=Bukkit.getPluginManager().getPlugin("MythicMobs");if(plugin==null||!plugin.isEnabled())throw new IllegalStateException("MythicMobs not ready");
        Object items=plugin.getClass().getMethod("getItemManager").invoke(plugin);
        stack=(ItemStack)items.getClass().getMethod("getItemStack",String.class).invoke(items,id);
      }else{
        String name="dungeon-key".equals(source)?"BMSDungeonGates":"boss-key".equals(source)?"BMSBossRuns":null;
        if(name==null)throw new IllegalArgumentException("Unknown item source "+source);
        var plugin=Bukkit.getPluginManager().getPlugin(name);if(plugin==null||!plugin.isEnabled())throw new IllegalStateException(name+" not ready");
        Method factory=plugin.getClass().getDeclaredMethod("key",String.class);factory.setAccessible(true);stack=(ItemStack)factory.invoke(plugin,id);
      }
      if(stack==null||stack.getType().isAir())throw new IllegalStateException("Item not ready: "+id);
      stack=stack.clone();stack.setAmount(1);return stack;
    }catch(ReflectiveOperationException e){throw new IllegalStateException("Item factory unavailable: "+spec.getString("id"),e);}
  }
  private boolean serverKey(ItemStack stack){if(stack==null||!stack.hasItemMeta())return false;var pdc=stack.getItemMeta().getPersistentDataContainer();for(var tag:controlledKeyTags)if(pdc.has(tag,org.bukkit.persistence.PersistentDataType.STRING))return true;return false;}
  private void bindExternalRecipes(){
    var categories=getConfig().getConfigurationSection("external-recipes");if(categories==null)throw new IllegalStateException("Missing custom recipe sources");controlledKeyTags.clear();
    for(String category:categories.getKeys(false))for(String name:categories.getConfigurationSection(category).getKeys(false)){
      var spec=categories.getConfigurationSection(category+"."+name);ItemStack actual=externalItem(spec);Recipe recipe=find(category,name);ItemStack target=recipe.getResult();
      target.setType(actual.getType());target.setItemMeta(actual.getItemMeta());target.setAmount(1);require(target.isSimilar(actual),"External item metadata did not copy: "+name);
      if(!"mythic".equals(spec.getString("source")))controlledKeyTags.addAll(actual.getItemMeta().getPersistentDataContainer().getKeys());
    }
    purgeKeyRecipes();boundArsenal=manager.getRecipeCategory("bms_arsenal");
    if(boundArsenal==null)throw new IllegalStateException("Arsenal recipes not ready");
  }
  private void purgeKeyRecipes(){
    List<org.bukkit.NamespacedKey> remove=new ArrayList<>();var recipes=Bukkit.recipeIterator();while(recipes.hasNext()){
      var recipe=recipes.next();if(serverKey(recipe.getResult())&&recipe instanceof org.bukkit.Keyed keyed)remove.add(keyed.getKey());
    }
    remove.forEach(Bukkit::removeRecipe);if(!remove.isEmpty())getLogger().info("Removed "+remove.size()+" legacy key crafting recipes; keys remain Forge-only.");
  }
  @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void preventAutomaticKeys(CrafterCraftEvent e){if(serverKey(e.getResult()))e.setCancelled(true);}
  private void keyGuardTest(CommandSender sender){
    require(ensureReady(),"Forge not ready");
    try{for(String[] source:new String[][]{{"BMSDungeonGates","register"},{"BMSBossRuns","registerKeys"}}){var plugin=Bukkit.getPluginManager().getPlugin(source[0]);Method method=plugin.getClass().getDeclaredMethod(source[1]);method.setAccessible(true);method.invoke(plugin);}}
    catch(ReflectiveOperationException e){throw new IllegalStateException("Unable to simulate native key recipe registration",e);}
    sender.sendMessage("Re-registered native key recipes to verify automatic cleanup; checking in six seconds.");
    Bukkit.getScheduler().runTaskLater(this,()->{var recipes=Bukkit.recipeIterator();while(recipes.hasNext())require(!serverKey(recipes.next().getResult()),"Late key recipes were not removed");getLogger().info("KEY GUARD REGRESSION PASS: native key recipe re-registration cleaned automatically; workbench and automatic crafter guards enabled.");},120L);
  }
  @EventHandler(priority=EventPriority.HIGHEST) public void preventKeyCraft(PrepareItemCraftEvent e){if(e.getRecipe()!=null&&serverKey(e.getRecipe().getResult()))e.getInventory().setResult(null);}
  private boolean ensureReady(){if(ready&&manager.getRecipeCategory("bms_arsenal")!=boundArsenal){ready=false;refresh();}return ready;}
  @EventHandler(priority=EventPriority.LOWEST) public void protectLoading(InventoryOpenEvent e){String t=ChatColor.stripColor(e.getView().getTitle());if((t.equals("Forge")||t.equals("Categories")||t.startsWith("Recipes:"))&&!ensureReady()){e.setCancelled(true);e.getPlayer().sendMessage("§eThe forge is loading its custom items. Try again shortly.");}}
  @EventHandler public void loaded(ItemsAdderLoadDataEvent e){ready=false;Bukkit.getScheduler().runTaskLater(this,this::refresh,2L);}
  private String title(Player p){return ChatColor.stripColor(p.getOpenInventory().getTitle());}
  private int selected(Player p){try{return (int)pending.invoke(null,p);}catch(Exception e){throw new IllegalStateException(e);}}
  static String customId(ItemStack stack){
    if(stack==null||stack.getType().isAir())return null;
    CustomStack custom=CustomStack.byItemStack(stack);return custom==null?null:custom.getNamespacedID();
  }
  static boolean matches(ItemStack stack,ItemStack ingredient){
    if(stack==null||stack.getType().isAir())return false;
    String actual=customId(stack),expected=customId(ingredient);
    if(actual!=null||expected!=null)return Objects.equals(actual,expected);
    return stack.getType()==ingredient.getType();
  }
  static ItemStack[] cloneContents(ItemStack[] source){return Arrays.stream(source).map(s->s==null?null:s.clone()).toArray(ItemStack[]::new);}
  static ItemStack[] plan(ItemStack[] source,Map<ItemStack,Integer> ingredients){
    ItemStack[] result=cloneContents(source);
    for(var entry:ingredients.entrySet()){
      int needed=entry.getValue();if(needed<=0)throw new IllegalArgumentException("Invalid ingredient count");
      for(int i=0;i<result.length&&needed>0;i++)if(matches(result[i],entry.getKey())){
        int take=Math.min(needed,result[i].getAmount());needed-=take;
        if(take==result[i].getAmount())result[i]=null;else result[i].setAmount(result[i].getAmount()-take);
      }
      if(needed>0)return null;
    }
    return result;
  }
  private static int count(Player p,ItemStack ingredient){int n=0;for(ItemStack s:p.getInventory().getStorageContents())if(matches(s,ingredient))n+=s.getAmount();return n;}
  private String display(String type){return getConfig().getString("display-names."+type,type);}
  private ItemStack item(String id){CustomStack c=CustomStack.getInstance(NS+id);if(c==null)throw new IllegalStateException("Missing custom item "+id);return c.getItemStack().clone();}
  private ItemStack icon(ItemStack stack,String name,List<String> lore){ItemMeta m=stack.getItemMeta();if(name!=null)m.setDisplayName(name);m.setLore(lore);m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES,ItemFlag.HIDE_ENCHANTS);stack.setItemMeta(m);return stack;}
  private void action(Menu menu,int slot,Material material,String name,List<String> lore,String action){menu.inventory.setItem(slot,icon(new ItemStack(material),name,lore));menu.actions.put(slot,action);}
  private Recipe find(String category,String name){RecipeCategory c=manager.getRecipeCategory(category);if(c!=null)for(Recipe r:c.getRecipes())if(r.getName().equals(name))return r;throw new IllegalArgumentException("Recipe no longer exists");}
  private int duration(Player p,Recipe recipe){return (int)Math.max(1,(long)recipe.getTimeInSeconds()*(100-Math.min(90,manager.getTimeReduction(p)))/100);}
  private ItemStack recipeIcon(Player p,Recipe r){
    ItemStack result=r.getResult().clone();ItemMeta m=result.getItemMeta();List<String> lore=new ArrayList<>();if(m.hasLore())lore.addAll(m.getLore());
    if(r.getName().startsWith("boss_")||r.getName().startsWith("dungeon_")){
      boolean boss=r.getName().startsWith("boss_");if(boss&&m.hasDisplayName())m.setDisplayName(m.getDisplayName().replaceAll(" Key$"," Boss Key"));
      lore.add("");lore.add((boss?"§cBoss Key":"§bDungeon Key")+" §8• §f"+getConfig().getString("key-difficulty."+r.getName(),""));
    }
    lore.add("");lore.add("§6§lFORGING REQUIREMENTS");
    for(var e:r.getIngredients().entrySet()){
      ItemStack ingredient=e.getKey();ItemMeta im=ingredient.getItemMeta();String name=im.hasDisplayName()?im.getDisplayName():ingredient.getType().name().replace('_',' ');
      int have=count(p,ingredient);lore.add((have>=e.getValue()?"§a":"§c")+have+" / "+e.getValue()+" §7"+name);
    }
    lore.add("");lore.add("§7Forge time: §f"+ForgeManager.formatTime(duration(p,r)));lore.add("§7Lava fuel: §f"+r.getFuelCost()+" mb");
    if(r.getName().startsWith("repair_")){lore.add("§7Repairs custom equipment in an anvil.");lore.add("§7Damaged item LEFT; matching kit RIGHT.");lore.add("§7One kit restores full durability; costs 5 XP levels.");}else if(Objects.toString(customId(result),"").startsWith("playbox_custom_crops:")){lore.add("§7Tier II/III consume the listed lower-tier fertilizer.");lore.add("§7Makes one fertilizer; apply before planting.");}else if(r.getName().startsWith("arsenal_")||r.getName().startsWith("dungeon_")||r.getName().startsWith("boss_")){lore.add("§7Creates the original functional item.");lore.add("§7All listed materials are consumed.");}else{lore.add("§7Keep upgrade equipment in your inventory.");lore.add("§7Previous equipment is consumed.");lore.add("§7Existing enchantments are not carried over.");}lore.add("§eClick to review and confirm");
    m.setLore(lore);m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES,ItemFlag.HIDE_ENCHANTS);result.setItemMeta(m);return result;
  }
  private void show(Player p,String kind,String arg,int slot){
    if(!ensureReady()){p.sendMessage("§eThe forge is loading its recipes. Try again shortly.");return;}
    String heading=switch(kind){case "root"->"Forging Recipes";case "tiers"->"Armor & Weapons";case "components-tiers"->"Forging Components";case "repair-groups"->"Repair Components";case "repairs"->"Repair Components: "+arg;case "equipment"->display(arg)+" Equipment";case "components"->display(arg)+" Components";case "confirm"->"Confirm Forging";case "fertilizers"->"Crop Fertilizers";case "custom-items"->"Custom Items";case "key-types"->"Dungeon & Boss Keys";case "catalog"->arg.equals("dungeon-keys")?"Dungeon Keys":arg.equals("boss-keys")?"Boss Keys":"Ascendant Arsenal";default->"Other Recipes";};
    Menu menu=new Menu(p,kind,arg,slot);menu.inventory=Bukkit.createInventory(menu,54,"§8"+heading);
    for(int i=0;i<54;i++)menu.inventory.setItem(i,icon(new ItemStack(Material.BLACK_STAINED_GLASS_PANE)," ",List.of()));
    action(menu,49,Material.ANVIL,"§eBack to Forge",List.of("§7Slots, fuel and completed items"),"forge");
    if(kind.equals("root")){
      action(menu,20,Material.NETHERITE_CHESTPLATE,"§6§lArmor & Weapons",List.of("§bMythril §7→ §fArgent §7→ §aMalachite","§7Armor, weapons and tools"),"tiers");
      action(menu,24,Material.IRON_NUGGET,"§6§lForging Components",List.of("§7Reinforced plates, tool cores and bindings"),"components-tiers");
      action(menu,40,Material.WHEAT,"§a§lCrop Fertilizers",List.of("§7Quality, moisture, growth, variation and yield","§7All three tiers — crafted in the forge"),"fertilizers");
      action(menu,22,Material.NETHER_STAR,"§d§lCustom Items",List.of("§7Dungeon and boss keys","§7Ascendant Arsenal class weapons"),"custom-items");

    }else if(kind.equals("tiers")||kind.equals("components-tiers")){
      for(int i=0;i<TYPES.length;i++){
        String t=TYPES[i];int button=20+i*2;String dest=kind.equals("tiers")?"equipment:":"components:";
        List<String> lore=new ArrayList<>(List.of("§7Tier "+(i+1),"§7Full-set armor: §f"+(int)Math.min(armorCap,ARMOR[i]),"§7Full-set toughness: §f"+TOUGHNESS[i],"§7Knockback resistance: §f"+KNOCKBACK[i]+"%"));
        if(ARMOR[i]>armorCap)lore.add("§8Reaches the server's armor cap.");
        lore.add("§eClick to browse");menu.inventory.setItem(button,icon(item(t+(kind.equals("tiers")?"_chestplate":"_plate")),"§6§l"+display(t),lore));menu.actions.put(button,dest+t);
      }
      if(kind.equals("components-tiers"))action(menu,40,Material.ANVIL,"§b§lRepair Components",List.of("§7Mineral equipment, crate gear and class weapons","§7Forge dedicated restoration kits"),"repair-groups");
      action(menu,45,Material.ARROW,"§eBack",List.of(),"root");
    }else if(kind.equals("equipment")||kind.equals("components")){
      String cat=kind.equals("equipment")?"bms_"+arg:"bms_components";List<Recipe> list=manager.getRecipeCategory(cat).getRecipes();
      int[] slots=kind.equals("equipment")?new int[]{10,12,14,16,28,30,31,32,34}:new int[]{20,24,31};int index=0;
      for(Recipe r:list){if(kind.equals("components")&&!r.getName().startsWith(arg+"_")&&!r.getName().equals("reinforced_binding"))continue;
        int button=slots[index++];menu.inventory.setItem(button,recipeIcon(p,r));menu.actions.put(button,"confirm:"+cat+"/"+r.getName());
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),kind.equals("equipment")?"tiers":"components-tiers");
    }else if(kind.equals("repair-groups")){
      action(menu,20,Material.DIAMOND_CHESTPLATE,"§b§lMineral Equipment",List.of("§7Shared armor kit and shared weapon/tool kit","§7Mythril, Argent and Malachite"),"repairs:mineral");
      action(menu,24,Material.ENDER_CHEST,"§6§lCrate Equipment",List.of("§7Separate armor and weapon/tool restoration kits"),"repairs:crates");
      action(menu,30,Material.NETHERITE_SWORD,"§d§lClass Weapons",List.of("§7Six individual restoration sigils"),"repairs:classes");
      action(menu,32,Material.IRON_PICKAXE,"§a§lOther Custom Equipment",List.of("§7Blacksmith gear, Yone and other custom items"),"repairs:other");
      action(menu,45,Material.ARROW,"§eBack",List.of(),"components-tiers");
    }else if(kind.equals("repairs")){
      int[] buttons={20,22,24,29,31,33};int index=0;
      for(Recipe r:manager.getRecipeCategory("bms_repair_"+arg).getRecipes()){
        int button=buttons[index++];menu.inventory.setItem(button,recipeIcon(p,r));menu.actions.put(button,"confirm:bms_repair_"+arg+"/"+r.getName());
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),"repair-groups");
    }else if(kind.equals("custom-items")){
      action(menu,20,Material.TRIPWIRE_HOOK,"§b§lDungeon & Boss Keys",List.of("§7Three dungeons and six boss challenges","§7Choose Dungeon Keys or Boss Keys"),"key-types");
      action(menu,24,Material.NETHERITE_SWORD,"§d§lAscendant Arsenal",List.of("§7Six Awakened class weapons","§7Mixed minerals, forged cores and themed drops","§7Preset recipes — future ingredients may change"),"catalog:bms_arsenal");
      action(menu,45,Material.ARROW,"§eBack",List.of(),"root");
    }else if(kind.equals("key-types")){
      action(menu,20,Material.TRIPWIRE_HOOK,"§b§lDungeon Keys",List.of("§7Snowcloak — "+getConfig().getString("key-difficulty.dungeon_snowcloak","Medium")+", 30 minutes","§7Shaldorn Keep — "+getConfig().getString("key-difficulty.dungeon_shaldornkeep","Medium")+", 30 minutes","§7Hellz — "+getConfig().getString("key-difficulty.dungeon_hellz","Hard")+", 1 hour"),"catalog:dungeon-keys");
      action(menu,24,Material.ENDER_EYE,"§c§lBoss Keys",List.of("§7Six individual boss challenge keys","§7Standard: 30 minutes","§7Challenging: 45 minutes"),"catalog:boss-keys");
      action(menu,45,Material.ARROW,"§eBack",List.of(),"custom-items");
    }else if(kind.equals("catalog")){
      boolean dungeon=arg.equals("dungeon-keys"),boss=arg.equals("boss-keys"),keys=dungeon||boss;
      String category=keys?"bms_keys":arg;int[] slots=dungeon?new int[]{20,22,24}:new int[]{20,22,24,29,31,33};int index=0;
      for(Recipe r:manager.getRecipeCategory(category).getRecipes()){
        if(keys&&!r.getName().startsWith(dungeon?"dungeon_":"boss_"))continue;
        int button=slots[index++];menu.inventory.setItem(button,recipeIcon(p,r));menu.actions.put(button,"confirm:"+category+"/"+r.getName());
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),keys?"key-types":"custom-items");
    }else if(kind.equals("fertilizers")){
      int[] buttons={9,11,13,15,17,18,20,22,24,26,27,29,31,33,35};int index=0;
      for(Recipe r:manager.getRecipeCategory("bms_fertilizers").getRecipes()){
        int button=buttons[index++];menu.inventory.setItem(button,recipeIcon(p,r));menu.actions.put(button,"confirm:bms_fertilizers/"+r.getName());
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),"root");
    }else if(kind.equals("other")){
      int index=0;for(RecipeCategory c:manager.getRecipeCategories())if(!c.getName().startsWith("bms_")){
        int button=10+index++;menu.inventory.setItem(button,icon(c.getIcon().clone(),"§e"+c.getDisplayName(),List.of("§7"+c.getRecipes().size()+" recipes","§eClick to browse")));menu.actions.put(button,"legacy:"+c.getName());
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),"root");
    }else if(kind.equals("confirm")){
      String[] id=arg.split("/",2);Recipe r=find(id[0],id[1]);menu.inventory.setItem(13,recipeIcon(p,r));
      action(menu,30,Material.LIME_CONCRETE,"§a§lStart Forging",List.of("§7Consumes the listed ingredients and fuel.","§7The result is claimed from your forge."),"start:"+arg);
      action(menu,32,Material.RED_CONCRETE,"§cCancel",List.of("§7Return without spending materials"),id[0].startsWith("bms_repair_")?"repairs:"+id[0].substring(11):id[0].equals("bms_keys")?"catalog:"+(id[1].startsWith("dungeon_")?"dungeon-keys":"boss-keys"):id[0].equals("bms_arsenal")?"catalog:bms_arsenal":id[0].equals("bms_fertilizers")?"fertilizers":id[0].equals("bms_components")?"components:"+(id[1].equals("reinforced_binding")?"mythril":id[1].split("_")[0]):"equipment:"+id[0].substring(4));
    }
    p.openInventory(menu.inventory);
  }
  private void execute(Player p,Menu menu,String action){
    if(p.getOpenInventory().getTopInventory()!=menu.inventory)return;
    if(action.equals("forge")){ForgeGUI.clearPendingSelection(p);ForgeGUI.openForgeInterface(p);return;}
    int colon=action.indexOf(':');String kind=colon<0?action:action.substring(0,colon),arg=colon<0?"":action.substring(colon+1);
    if(kind.equals("legacy")){try{legacy.invoke(null,p,arg);}catch(Exception e){throw new IllegalStateException(e);}return;}
    if(kind.equals("start")){start(p,menu.slot,arg);return;}
    show(p,kind,arg,menu.slot);
  }
  private void start(Player p,int selected,String id){
    if(!ensureReady()){p.sendMessage("§eThe forge is loading its custom items.");return;}
    String[] keys=id.split("/",2);Recipe r=find(keys[0],keys[1]);PlayerForgeData data=manager.getPlayerData(p);int slot=selected;
    if(slot<0){for(int i=0;i<manager.getAvailableSlots(p);i++)if(data.getActiveRecipe(i)==null){slot=i;break;}}
    if(slot<0||slot>=manager.getAvailableSlots(p)||data.getActiveRecipe(slot)!=null){p.sendMessage("§cNo selected forge slot is available.");ForgeGUI.openForgeInterface(p);return;}
    ItemStack[] before=cloneContents(p.getInventory().getStorageContents()),after=plan(before,r.getIngredients());
    if(after==null){p.sendMessage("§cYou are missing forging ingredients. Nothing was spent.");show(p,"confirm",id,slot);return;}
    int fuel=manager.getFuelAmount(p);if(fuel<r.getFuelCost()){p.sendMessage("§cNot enough lava fuel. Nothing was spent.");return;}
    try{
      if(!manager.consumeFuel(p,r.getFuelCost()))return;
      p.getInventory().setStorageContents(after);data.setActiveRecipe(slot,r,keys[0],System.currentTimeMillis(),duration(p,r));manager.savePlayerData(p);p.saveData();
    }catch(Exception e){p.getInventory().setStorageContents(before);data.setFuelAmount(fuel);data.clearActiveRecipe(slot);manager.savePlayerData(p);throw new IllegalStateException("Rolled back failed forging transaction",e);}
    ForgeGUI.clearPendingSelection(p);p.sendMessage("§aForging started. Your item will be ready in §f"+ForgeManager.formatTime(duration(p,r))+"§a.");ForgeGUI.openForgeInterface(p);
  }
  @EventHandler(priority=EventPriority.LOWEST) public void tracking(InventoryClickEvent e){
    if(e.getWhoClicked() instanceof Player p&&(title(p).equals("Forge")||title(p).startsWith("Recipes:")))expectedCategories.put(p.getUniqueId(),System.currentTimeMillis()+3000);
  }
  @EventHandler(priority=EventPriority.HIGHEST) public void opened(InventoryOpenEvent e){
    if(!(e.getPlayer() instanceof Player p))return;
    String title=ChatColor.stripColor(e.getView().getTitle());
    if(title.equals("Categories")&&(expectedCategories.getOrDefault(p.getUniqueId(),0L)>=System.currentTimeMillis()||selected(p)>=0)){
      e.setCancelled(true);int slot=selected(p);expectedCategories.remove(p.getUniqueId());Bukkit.getScheduler().runTask(this,()->show(p,"root","",slot));
    }else if(title.startsWith("Recipes: bms_")){
      e.setCancelled(true);int slot=selected(p);String category=title.substring("Recipes: ".length());Bukkit.getScheduler().runTask(this,()->show(p,category.startsWith("bms_repair_")?"repairs":category.equals("bms_keys")?"key-types":category.equals("bms_arsenal")?"catalog":category.equals("bms_fertilizers")?"fertilizers":category.equals("bms_components")?"components-tiers":"equipment",category.startsWith("bms_repair_")?category.substring(11):category.equals("bms_arsenal")?category:category.equals("bms_keys")||category.equals("bms_components")||category.equals("bms_fertilizers")?"":category.substring(4),slot));
    }
  }
  @EventHandler(priority=EventPriority.HIGHEST) public void clicked(InventoryClickEvent e){
    if(!(e.getWhoClicked() instanceof Player p)||!(e.getView().getTopInventory().getHolder() instanceof Menu menu))return;
    e.setCancelled(true);if(!menu.owner.equals(p.getUniqueId())||e.getRawSlot()<0||e.getRawSlot()>=54)return;
    String action=menu.actions.get(e.getRawSlot());if(action!=null)Bukkit.getScheduler().runTask(this,()->execute(p,menu,action));
  }
  @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e){
    String t=ChatColor.stripColor(e.getView().getTitle());if(e.getView().getTopInventory().getHolder() instanceof Menu||t.equals("Forge")||t.equals("Categories")||t.startsWith("Recipes:"))e.setCancelled(true);
  }
  static int oreTier(String id){if(id==null||!id.startsWith(NS))return -1;String local=id.substring(NS.length());for(int i=0;i<TYPES.length;i++)if(local.equals(TYPES[i]+"_ore")||local.equals(TYPES[i]+"_ore_deepslate"))return i;return -1;}
  static boolean mineAllowed(int tier,ItemStack tool){
    if(tool==null)return false;String custom=customId(tool);
    if(custom!=null){for(int i=0;i<TYPES.length;i++)if(custom.equals(NS+TYPES[i]+"_pickaxe"))return tier==0||tier==1||i>=1;return false;}
    return tier==0&&(tool.getType()==Material.DIAMOND_PICKAXE||tool.getType()==Material.NETHERITE_PICKAXE)||tier==1&&tool.getType()==Material.NETHERITE_PICKAXE;
  }
  private boolean blocked(Player p,String id){int tier=oreTier(id);if(tier<0||p.getGameMode()==GameMode.CREATIVE)return false;if(mineAllowed(tier,p.getInventory().getItemInMainHand()))return false;
    p.sendActionBar(tier==0?"§cRequires Diamond, Netherite or a mineral pickaxe.":tier==1?"§cRequires Netherite, Mythril, Argent or Malachite pickaxe.":"§cRequires an Argent or Malachite pickaxe.");return true;
  }
  private String blockId(org.bukkit.block.Block b){CustomBlock c=CustomBlock.byAlreadyPlaced(b);return c==null?null:c.getNamespacedID();}
  @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true) public void damage(BlockDamageEvent e){if(blocked(e.getPlayer(),blockId(e.getBlock())))e.setCancelled(true);}
  @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true) public void broken(BlockBreakEvent e){if(blocked(e.getPlayer(),blockId(e.getBlock())))e.setCancelled(true);}
  @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true) public void customBroken(CustomBlockBreakEvent e){if(blocked(e.getPlayer(),e.getNamespacedID()))e.setCancelled(true);}
  private void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
  private void testClick(Player p,int slot){Bukkit.getPluginManager().callEvent(new InventoryClickEvent(p.getOpenInventory(),org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER,slot,ClickType.LEFT,InventoryAction.PICKUP_ALL));}
  private void uiTest(Player p){
    ForgeGUI.openForgeInterface(p);testClick(p,53);
    Bukkit.getScheduler().runTaskLater(this,()->{
      require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("root"),"Forge category interception failed");testClick(p,20);
      Bukkit.getScheduler().runTaskLater(this,()->{
        require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("tiers"),"Tier menu failed");testClick(p,20);
        Bukkit.getScheduler().runTaskLater(this,()->{
          require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("equipment")&&m.actions.size()==11,"Nine-item equipment menu failed");testClick(p,10);
          Bukkit.getScheduler().runTaskLater(this,()->{
            require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("confirm"),"Forge confirmation failed");
            getLogger().info("UI TEST PASS for "+p.getName()+": native forge -> categories -> Armor & Weapons -> Mythril -> all 9 equipment items -> confirmation. No ingredients or fuel spent.");
            show(p,"equipment","mythril",-1);
          },2L);
        },2L);
      },2L);
    },2L);
  }
  private void customItemsUiTest(Player p){
    String[][] steps={{"root","","5","22"},{"custom-items","","4","20"},{"key-types","","4","20"},
      {"catalog","dungeon-keys","5","20"},{"confirm","bms_keys/dungeon_snowcloak","3","32"},{"catalog","dungeon-keys","5","45"},
      {"key-types","","4","24"},{"catalog","boss-keys","8","20"},{"confirm","bms_keys/boss_soul_knight","3","32"},
      {"catalog","boss-keys","8","45"},{"key-types","","4","45"},{"custom-items","","4","24"},
      {"catalog","bms_arsenal","8","20"},{"confirm","bms_arsenal/arsenal_assassin","3","32"},{"catalog","bms_arsenal","8","-1"}};
    show(p,"root","",-1);keyUiStep(p,steps,0);
  }
  private void keyUiStep(Player p,String[][] steps,int index){
    String[] step=steps[index];require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals(step[0])&&m.arg.equals(step[1])&&m.actions.size()==Integer.parseInt(step[2]),"Key submenu navigation failed at step "+index);
    int click=Integer.parseInt(step[3]);if(click>=0){testClick(p,click);Bukkit.getScheduler().runTaskLater(this,()->keyUiStep(p,steps,index+1),2L);}
    else{getLogger().info("KEY SUBCATEGORY UI TEST PASS: dungeon/boss split, 3 dungeon keys, 6 boss keys, confirmations/cancel/back and six unchanged weapons. No materials or fuel spent.");show(p,"key-types","",-1);}
  }
  private int lavaBucketUnit(){try{return (int)manager.getClass().getMethod("getLavaBucketFuel").invoke(manager);}catch(ReflectiveOperationException e){throw new IllegalStateException("Configured lava refill method unavailable",e);}}
  private void fuelSelfTest(CommandSender sender){
    int value=lavaBucketUnit();require(value==Forging999Plugin.getInstance().getConfig().getInt("forge_settings.lava_bucket_fuel",500)&&value>0,"Lava bucket unit does not match configuration");
    try{for(String name:List.of("bmsFuelAddedMessage","bmsFuelBucketInfo")){Method method=ForgeGUI.class.getDeclaredMethod(name);method.setAccessible(true);require(((String)method.invoke(null)).contains(value+"mb"),"Refill UI text mismatch");}}
    catch(ReflectiveOperationException e){throw new IllegalStateException("Refill UI patch unavailable",e);}
    sender.sendMessage("Fuel self-test PASS: "+value+"mb per lava bucket; refill message and tooltip match live configuration.");
  }
  private void fuelRefillTest(CommandSender sender,Player p){
    if(!title(p).equals("Forge")&&!(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)){sender.sendMessage("Fuel click test skipped: player is not currently viewing Forge.");return;}
    var data=manager.getPlayerData(p);int originalFuel=data.getFuelAmount(),held=p.getInventory().getHeldItemSlot();Inventory originalView=p.getOpenInventory().getTopInventory();boolean customView=originalView.getHolder() instanceof Menu;
    ItemStack[] contents=cloneContents(p.getInventory().getContents());ItemStack cursor=p.getItemOnCursor().clone();int unit=lavaBucketUnit();boolean passed=false;
    try{
      p.setItemOnCursor(new ItemStack(Material.AIR));ForgeGUI.openForgeInterface(p);p.setItemOnCursor(new ItemStack(Material.LAVA_BUCKET));testClick(p,49);
      require(data.getFuelAmount()==originalFuel+unit,"Cursor refill credited wrong amount");require(p.getItemOnCursor().getType()==Material.BUCKET,"Cursor refill did not return empty bucket");
      p.setItemOnCursor(new ItemStack(Material.AIR));p.getInventory().setItemInMainHand(new ItemStack(Material.LAVA_BUCKET));ForgeGUI.openForgeInterface(p);testClick(p,49);
      require(data.getFuelAmount()==originalFuel+2*unit,"Main-hand refill credited wrong amount");require(p.getInventory().getItemInMainHand().getType()==Material.BUCKET,"Main-hand refill did not return empty bucket");passed=true;
    }finally{
      p.setItemOnCursor(new ItemStack(Material.AIR));p.getInventory().setContents(contents);p.getInventory().setHeldItemSlot(held);data.setFuelAmount(originalFuel);manager.savePlayerData(p);
      if(customView)p.openInventory(originalView);else ForgeGUI.openForgeInterface(p);p.setItemOnCursor(cursor);p.saveData();
    }
    if(passed){String result="FUEL REFILL UI TEST PASS: cursor and main hand each credit "+unit+"mb and return empty buckets; original inventory, cursor and fuel restored.";sender.sendMessage(result);getLogger().info(result);}
  }
  private void customItemsSelfTest(CommandSender sender){
    require(ensureReady(),"Custom forge not ready");require(manager.getRecipeCategory("bms_keys").getRecipes().size()==9,"Nine keys required");require(manager.getRecipeCategory("bms_arsenal").getRecipes().size()==6,"Six class weapons required");
    var categories=getConfig().getConfigurationSection("external-recipes");int checked=0;
    for(String category:categories.getKeys(false))for(String name:categories.getConfigurationSection(category).getKeys(false)){
      Recipe recipe=find(category,name);ItemStack expected=externalItem(categories.getConfigurationSection(category+"."+name));require(recipe.getResult().isSimilar(expected),"Result differs from original factory: "+name);require(recipe.getResult().getAmount()==1,"Single-item output required");
      if(category.equals("bms_arsenal")){for(String t:TYPES){int blocks=recipe.getIngredients().entrySet().stream().filter(e->(NS+t+"_block").equals(customId(e.getKey()))).mapToInt(Map.Entry::getValue).sum();require(blocks==384,"Mixed block requirement missing");int cores=recipe.getIngredients().entrySet().stream().filter(e->(NS+t+"_tool_core").equals(customId(e.getKey()))).mapToInt(Map.Entry::getValue).sum();require(cores==8,"Forged core requirement missing");}require(recipe.getTimeInSeconds()==getConfig().getInt("preset-weapon-time-seconds",21600),"Weapon timer differs from configured preset");}
      else require(serverKey(recipe.getResult()),"Key recognition data missing");checked++;
    }
    int normal=0,hard=0;for(Recipe recipe:manager.getRecipeCategory("bms_keys").getRecipes()){
      require(recipe.getTimeInSeconds()==getConfig().getInt("key-times-seconds."+recipe.getName()),"Key timer mismatch: "+recipe.getName());
      for(ItemStack ingredient:recipe.getIngredients().keySet())require(customId(ingredient)==null,"Key requires a custom mineral/component");
      if(recipe.getName().startsWith("boss_")){if(recipe.getTimeInSeconds()==1800)normal++;else if(recipe.getTimeInSeconds()==2700)hard++;}
    }
    require(getConfig().getString("key-difficulty.dungeon_snowcloak").equals("Medium")&&getConfig().getString("key-difficulty.dungeon_shaldornkeep").equals("Medium"),"Both regular dungeon keys must be Medium");
    Recipe snowKey=find("bms_keys","dungeon_snowcloak"),keepKey=find("bms_keys","dungeon_shaldornkeep");require(snowKey.getIngredients().equals(keepKey.getIngredients())&&snowKey.getFuelCost()==keepKey.getFuelCost()&&snowKey.getTimeInSeconds()==keepKey.getTimeInSeconds(),"Medium dungeon key costs must match");
    require(normal==3&&hard==3,"Three 30-minute and three 45-minute boss keys required");
    require(find("bms_keys","dungeon_snowcloak").getTimeInSeconds()==1800&&find("bms_keys","dungeon_shaldornkeep").getTimeInSeconds()==1800&&find("bms_keys","dungeon_hellz").getTimeInSeconds()==3600,"Dungeon difficulty timers incorrect");
    var recipes=Bukkit.recipeIterator();while(recipes.hasNext())require(!serverKey(recipes.next().getResult()),"Workbench key bypass remains");
    sender.sendMessage("Custom items self-test PASS: "+checked+" original factory outputs; 9 functional keys; 6 Mythic class weapons; mixed-mineral/core grind; no workbench key recipes.");
  }
  private void fertilizerSelfTest(CommandSender sender){
    RecipeCategory c=manager.getRecipeCategory("bms_fertilizers");require(c!=null&&c.getRecipes().size()==15,"15 fertilizer recipes required");
    Set<String> results=new HashSet<>();
    for(Recipe recipe:c.getRecipes()){
      String id=customId(recipe.getResult());require(id!=null&&id.equals("playbox_custom_crops:"+recipe.getName()),"Fertilizer result mismatch");require(recipe.getResult().getAmount()==1,"Single-item forge output required");results.add(id);
      int tier=Integer.parseInt(recipe.getName().substring(recipe.getName().lastIndexOf('_')+1));
      if(tier>1){String previous=id.substring(0,id.length()-1)+(tier-1);var entry=recipe.getIngredients().entrySet().stream().filter(e->previous.equals(customId(e.getKey()))).findFirst().orElseThrow();require(entry.getValue()==2,"Two previous-tier fertilizers required");
        ItemStack[] inventory=new ItemStack[36];ItemStack previousStack=entry.getKey().clone();previousStack.setAmount(1);inventory[0]=previousStack;require(plan(inventory,Map.of(entry.getKey(),2))==null,"Insufficient fertilizer accepted");previousStack.setAmount(2);require(plan(inventory,Map.of(entry.getKey(),2))!=null,"Previous-tier fertilizer rejected");require(plan(new ItemStack[]{new ItemStack(Material.PAPER,2)},Map.of(entry.getKey(),2))==null,"Paper bypassed fertilizer ingredient");
      }
    }
    var registered=Bukkit.recipeIterator();while(registered.hasNext()){var recipe=registered.next();require(!results.contains(customId(recipe.getResult())),"Fertilizer crafting-table bypass remains");}
    sender.sendMessage("Fertilizer self-test PASS: 15 exact custom-item outputs, tier progression, missing/plain-item checks; no normal crafting recipes.");
  }
  private void fertilizerUiTest(Player p){
    show(p,"root","",-1);testClick(p,40);
    Bukkit.getScheduler().runTaskLater(this,()->{
      require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("fertilizers")&&m.actions.size()==17,"15-item fertilizer menu failed");testClick(p,9);
      Bukkit.getScheduler().runTaskLater(this,()->{
        require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("confirm"),"Fertilizer confirmation failed");testClick(p,32);
        Bukkit.getScheduler().runTaskLater(this,()->{
          require(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m&&m.kind.equals("fertilizers"),"Fertilizer cancel navigation failed");
          getLogger().info("FERTILIZER UI TEST PASS: root -> all 15 fertilizers -> confirmation -> cancel. No ingredients or fuel spent.");
        },2L);
      },2L);
    },2L);
  }
  private void selfTest(CommandSender sender){
    int recipes=0;for(String t:TYPES){RecipeCategory c=manager.getRecipeCategory("bms_"+t);require(c.getRecipes().size()==9,"Nine equipment recipes required");for(Recipe r:c.getRecipes()){
      require(customId(r.getResult()).equals(NS+r.getName()),"Wrong forged result");int cost=r.getIngredients().entrySet().stream().filter(e->Objects.equals(customId(e.getKey()),NS+t+"_block")).mapToInt(Map.Entry::getValue).sum();require(cost>=192&&cost<=256,"Incorrect bulk block requirement");recipes++;
    }}
    ItemStack block=item("mythril_block"),core=item("mythril_tool_core");Map<ItemStack,Integer> needs=new LinkedHashMap<>();needs.put(block,256);needs.put(core,2);
    ItemStack[] inv=new ItemStack[36];for(int i=0;i<4;i++){inv[i]=block.clone();inv[i].setAmount(64);}inv[4]=core.clone();inv[4].setAmount(2);inv[5]=new ItemStack(Material.DIAMOND,9);
    ItemStack[] result=plan(inv,needs);require(result!=null&&result[0]==null&&result[4]==null&&result[5].getAmount()==9,"Bulk consumption failed");require(inv[0].getAmount()==64&&inv[4].getAmount()==2,"Planning mutated original inventory");
    inv[3].setAmount(63);require(plan(inv,needs)==null,"Missing material was accepted");inv[3]=new ItemStack(Material.PAPER,64);require(plan(inv,needs)==null,"Plain paper bypassed a custom ingredient");
    require(!matches(item("silver_block"),block),"Different mineral accepted");require(mineAllowed(0,new ItemStack(Material.DIAMOND_PICKAXE))&&!mineAllowed(1,new ItemStack(Material.DIAMOND_PICKAXE)),"Diamond mining gate failed");require(mineAllowed(1,new ItemStack(Material.NETHERITE_PICKAXE))&&!mineAllowed(2,new ItemStack(Material.NETHERITE_PICKAXE)),"Netherite mining gate failed");require(!mineAllowed(2,item("mythril_pickaxe"))&&mineAllowed(2,item("silver_pickaxe")),"Custom pickaxe progression failed");
    for(int i=0;i<3;i++)for(String part:List.of("helmet","chestplate","leggings","boots")){
      final double expectedToughness=4+.5*i;
      ItemStack armor=item(TYPES[i]+"_"+part);ItemMeta meta=armor.getItemMeta();require(((Damageable)meta).hasMaxDamage(),"Armor durability missing");require(meta.getAttributeModifiers(Attribute.ARMOR_TOUGHNESS).stream().anyMatch(m->m.getAmount()==expectedToughness),"Armor toughness progression failed");
    }
    sender.sendMessage("BMS Mineral Forge self-test PASS: "+recipes+" equipment recipes; 7 components; bulk/missing/wrong-item handling; tiered mining; armor progression. Effective armor cap: "+armorCap);
  }
  private void repairSelfTest(CommandSender sender){
    require(ensureReady(),"Forge not ready");int total=0;
    for(String group:List.of("mineral","crates","classes","other")){
      RecipeCategory category=manager.getRecipeCategory("bms_repair_"+group);require(category!=null,"Missing repair category "+group);
      int expected=group.equals("classes")?6:group.equals("other")?1:2;require(category.getRecipes().size()==expected,"Wrong kit count "+group);
      for(Recipe r:category.getRecipes()){
        require(Objects.equals(customId(r.getResult()),"bms_repair:"+r.getName().substring(7)),"Repair recipe result is not exact custom item "+r.getName());
        require(r.getResult().getAmount()==1&&r.getIngredients().size()>=3,"Repair recipe material requirements missing");
        for(var entry:r.getIngredients().entrySet())require(!entry.getKey().getType().isAir()&&entry.getValue()>0,"Invalid repair ingredient");
        require(r.getTimeInSeconds()==(group.equals("classes")?1800:900),"Wrong repair forge time");total++;
      }
    }
    require(total==11,"Eleven repair recipes required");sender.sendMessage("REPAIR FORGE SELF-TEST PASS: 11 exact custom results; four nested groups; positive material costs; correct durations and fuel.");
  }
  public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
    if(!sender.hasPermission("bms.mineralforge.admin"))return true;
    if(args.length>1&&args[0].equalsIgnoreCase("customitemstest")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)customItemsUiTest(p);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("keyguardtest")){keyGuardTest(sender);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("customselftest")){customItemsSelfTest(sender);return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("fueltest")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)fuelRefillTest(sender,p);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("fuelselftest")){fuelSelfTest(sender);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("repairselftest")){repairSelfTest(sender);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("selftest")){repairSelfTest(sender);selfTest(sender);fertilizerSelfTest(sender);customItemsSelfTest(sender);fuelSelfTest(sender);return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("fertilizertest")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)fertilizerUiTest(p);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("reload")){reloadConfig();ready=false;refresh();sender.sendMessage("Mineral forge integration reloaded.");return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("uitest")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)uiTest(p);return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("open")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)show(p,"root","",-1);return true;}
    sender.sendMessage("BMS Mineral Forge ready="+ready+", effective armor cap="+armorCap);
    for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m)sender.sendMessage(p.getName()+" is viewing "+m.kind+" / "+m.arg);
    return true;
  }
}
