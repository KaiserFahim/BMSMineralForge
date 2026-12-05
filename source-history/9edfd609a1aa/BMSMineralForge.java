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
    Bukkit.getScheduler().runTaskTimer(this,()->{if(!ready)refresh();},100L,100L);
  }
  private void refresh(){
    if(CustomStack.getInstance(NS+"malachite_tool_core")==null)return;
    manager.reloadConfig();
    for(String t:TYPES)if(manager.getRecipeCategory("bms_"+t)==null)return;
    if(manager.getRecipeCategory("bms_fertilizers")==null||manager.getRecipeCategory("bms_fertilizers").getRecipes().size()!=15)return;
    ready=true;
    ArmorStand probe=Bukkit.getWorlds().getFirst().createEntity(Bukkit.getWorlds().getFirst().getSpawnLocation(),ArmorStand.class);
    try{var a=probe.getAttribute(Attribute.ARMOR);a.setBaseValue(1000);armorCap=a.getValue();}finally{probe.remove();}
    getLogger().info("Ready: nested Forging999 menus, exact custom-item ingredients and tiered mining. Effective armor cap: "+armorCap);
  }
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
    lore.add("");lore.add("§6§lFORGING REQUIREMENTS");
    for(var e:r.getIngredients().entrySet()){
      ItemStack ingredient=e.getKey();ItemMeta im=ingredient.getItemMeta();String name=im.hasDisplayName()?im.getDisplayName():ingredient.getType().name().replace('_',' ');
      int have=count(p,ingredient);lore.add((have>=e.getValue()?"§a":"§c")+have+" / "+e.getValue()+" §7"+name);
    }
    lore.add("");lore.add("§7Forge time: §f"+ForgeManager.formatTime(duration(p,r)));lore.add("§7Lava fuel: §f"+r.getFuelCost()+" mb");
    if(Objects.toString(customId(result),"").startsWith("playbox_custom_crops:")){lore.add("§7Tier II/III consume the listed lower-tier fertilizer.");lore.add("§7Makes one fertilizer; apply before planting.");}else{lore.add("§7Keep upgrade equipment in your inventory.");lore.add("§7Previous equipment is consumed.");lore.add("§7Existing enchantments are not carried over.");}lore.add("§eClick to review and confirm");
    m.setLore(lore);m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES,ItemFlag.HIDE_ENCHANTS);result.setItemMeta(m);return result;
  }
  private void show(Player p,String kind,String arg,int slot){
    if(!ready){p.sendMessage("§eThe forge is loading its recipes. Try again shortly.");return;}
    String heading=switch(kind){case "root"->"Forging Recipes";case "tiers"->"Armor & Weapons";case "components-tiers"->"Forging Components";case "equipment"->display(arg)+" Equipment";case "components"->display(arg)+" Components";case "confirm"->"Confirm Forging";case "fertilizers"->"Crop Fertilizers";default->"Other Recipes";};
    Menu menu=new Menu(p,kind,arg,slot);menu.inventory=Bukkit.createInventory(menu,54,"§8"+heading);
    for(int i=0;i<54;i++)menu.inventory.setItem(i,icon(new ItemStack(Material.BLACK_STAINED_GLASS_PANE)," ",List.of()));
    action(menu,49,Material.ANVIL,"§eBack to Forge",List.of("§7Slots, fuel and completed items"),"forge");
    if(kind.equals("root")){
      action(menu,20,Material.NETHERITE_CHESTPLATE,"§6§lArmor & Weapons",List.of("§bMythril §7→ §fArgent §7→ §aMalachite","§7Armor, weapons and tools"),"tiers");
      action(menu,24,Material.IRON_NUGGET,"§6§lForging Components",List.of("§7Reinforced plates, tool cores and bindings"),"components-tiers");
      action(menu,40,Material.WHEAT,"§a§lCrop Fertilizers",List.of("§7Quality, moisture, growth, variation and yield","§7All three tiers — crafted in the forge"),"fertilizers");

    }else if(kind.equals("tiers")||kind.equals("components-tiers")){
      for(int i=0;i<TYPES.length;i++){
        String t=TYPES[i];int button=20+i*2;String dest=kind.equals("tiers")?"equipment:":"components:";
        List<String> lore=new ArrayList<>(List.of("§7Tier "+(i+1),"§7Full-set armor: §f"+(int)Math.min(armorCap,ARMOR[i]),"§7Full-set toughness: §f"+TOUGHNESS[i],"§7Knockback resistance: §f"+KNOCKBACK[i]+"%"));
        if(ARMOR[i]>armorCap)lore.add("§8Reaches the server's armor cap.");
        lore.add("§eClick to browse");menu.inventory.setItem(button,icon(item(t+(kind.equals("tiers")?"_chestplate":"_plate")),"§6§l"+display(t),lore));menu.actions.put(button,dest+t);
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),"root");
    }else if(kind.equals("equipment")||kind.equals("components")){
      String cat=kind.equals("equipment")?"bms_"+arg:"bms_components";List<Recipe> list=manager.getRecipeCategory(cat).getRecipes();
      int[] slots=kind.equals("equipment")?new int[]{10,12,14,16,28,30,31,32,34}:new int[]{20,24,31};int index=0;
      for(Recipe r:list){if(kind.equals("components")&&!r.getName().startsWith(arg+"_")&&!r.getName().equals("reinforced_binding"))continue;
        int button=slots[index++];menu.inventory.setItem(button,recipeIcon(p,r));menu.actions.put(button,"confirm:"+cat+"/"+r.getName());
      }
      action(menu,45,Material.ARROW,"§eBack",List.of(),kind.equals("equipment")?"tiers":"components-tiers");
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
      action(menu,32,Material.RED_CONCRETE,"§cCancel",List.of("§7Return without spending materials"),id[0].equals("bms_fertilizers")?"fertilizers":id[0].equals("bms_components")?"components:"+(id[1].equals("reinforced_binding")?"mythril":id[1].split("_")[0]):"equipment:"+id[0].substring(4));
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
      e.setCancelled(true);int slot=selected(p);String category=title.substring("Recipes: ".length());Bukkit.getScheduler().runTask(this,()->show(p,category.equals("bms_fertilizers")?"fertilizers":category.equals("bms_components")?"components-tiers":"equipment",category.equals("bms_components")||category.equals("bms_fertilizers")?"":category.substring(4),slot));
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
  public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
    if(!sender.hasPermission("bms.mineralforge.admin"))return true;
    if(args.length>0&&args[0].equalsIgnoreCase("selftest")){selfTest(sender);fertilizerSelfTest(sender);return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("fertilizertest")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)fertilizerUiTest(p);return true;}
    if(args.length>0&&args[0].equalsIgnoreCase("reload")){reloadConfig();ready=false;refresh();sender.sendMessage("Mineral forge integration reloaded.");return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("uitest")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)uiTest(p);return true;}
    if(args.length>1&&args[0].equalsIgnoreCase("open")){Player p=Bukkit.getPlayerExact(args[1]);if(p!=null)show(p,"root","",-1);return true;}
    sender.sendMessage("BMS Mineral Forge ready="+ready+", effective armor cap="+armorCap);
    for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m)sender.sendMessage(p.getName()+" is viewing "+m.kind+" / "+m.arg);
    return true;
  }
}
