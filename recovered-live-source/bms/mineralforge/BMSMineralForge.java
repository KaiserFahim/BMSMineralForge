/*
 * Decompiled with CFR 0.152.
 */
package bms.mineralforge;

import com.forging999.Forging999Plugin;
import com.forging999.data.PlayerForgeData;
import com.forging999.gui.ForgeGUI;
import com.forging999.managers.ForgeManager;
import com.forging999.models.RecipeCategory;
import dev.lone.itemsadder.api.CustomBlock;
import dev.lone.itemsadder.api.CustomStack;
import dev.lone.itemsadder.api.Events.CustomBlockBreakEvent;
import dev.lone.itemsadder.api.Events.ItemsAdderLoadDataEvent;
import java.lang.invoke.CallSite;
import java.lang.invoke.LambdaMetafactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BMSMineralForge
extends JavaPlugin
implements Listener,
CommandExecutor {
    static final String NS = "bms_minerals:";
    static final String[] TYPES = new String[]{"mythril", "silver", "malachite"};
    static final int[] ARMOR = new int[]{22, 26, 30};
    static final int[] TOUGHNESS = new int[]{16, 18, 20};
    static final int[] KNOCKBACK = new int[]{50, 60, 70};
    private ForgeManager manager;
    private Method pending;
    private Method legacy;
    private final Map<UUID, Long> expectedCategories = new HashMap<UUID, Long>();
    private boolean ready = false;
    private double armorCap = 30.0;
    private RecipeCategory boundArsenal;
    private long lastPendingNotice = 0L;
    private final Set<NamespacedKey> controlledKeyTags = new HashSet<NamespacedKey>();

    public void onEnable() {
        this.saveDefaultConfig();
        this.manager = Forging999Plugin.getInstance().getForgeManager();
        try {
            this.pending = ForgeGUI.class.getDeclaredMethod("getPendingSlot", Player.class);
            this.pending.setAccessible(true);
            this.legacy = ForgeGUI.class.getDeclaredMethod("openRecipeSelectionForCategory", Player.class, String.class);
            this.legacy.setAccessible(true);
        }
        catch (Exception exception) {
            throw new IllegalStateException("Unsupported Forging999 integration", exception);
        }
        this.getCommand("mineralforgeadmin").setExecutor((CommandExecutor)this);
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this);
        Bukkit.getScheduler().runTaskTimer((Plugin)this, () -> {
            if (this.ready && this.manager.getRecipeCategory("bms_arsenal") != this.boundArsenal) {
                this.ready = false;
            }
            if (!this.ready) {
                this.refresh();
            } else {
                this.purgeKeyRecipes();
            }
        }, 100L, 100L);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void refresh() {
        if (CustomStack.getInstance((String)"bms_minerals:malachite_tool_core") == null || CustomStack.getInstance((String)"bms_repair:artisan") == null) {
            return;
        }
        this.manager.reloadConfig();
        for (String string : TYPES) {
            if (this.manager.getRecipeCategory("bms_" + string) != null) continue;
            return;
        }
        if (this.manager.getRecipeCategory("bms_fertilizers") == null || this.manager.getRecipeCategory("bms_fertilizers").getRecipes().size() != 15) {
            return;
        }
        try {
            this.bindExternalRecipes();
        }
        catch (Exception exception) {
            if (System.currentTimeMillis() - this.lastPendingNotice > 30000L) {
                this.getLogger().info("Waiting for custom forge items: " + exception.getMessage());
                this.lastPendingNotice = System.currentTimeMillis();
            }
            return;
        }
        this.ready = true;
        ArmorStand armorStand = (ArmorStand)((World)Bukkit.getWorlds().getFirst()).createEntity(((World)Bukkit.getWorlds().getFirst()).getSpawnLocation(), ArmorStand.class);
        try {
            AttributeInstance attributeInstance = armorStand.getAttribute(Attribute.ARMOR);
            attributeInstance.setBaseValue(1000.0);
            this.armorCap = attributeInstance.getValue();
        }
        finally {
            armorStand.remove();
        }
        this.getLogger().info("Ready: nested Forging999 menus, exact custom-item ingredients and tiered mining. Effective armor cap: " + this.armorCap);
    }

    private ItemStack externalItem(ConfigurationSection configurationSection) {
        try {
            ItemStack itemStack;
            String string = configurationSection.getString("source");
            String string2 = configurationSection.getString("id");
            if ("mythic".equals(string)) {
                Plugin plugin = Bukkit.getPluginManager().getPlugin("MythicMobs");
                if (plugin == null || !plugin.isEnabled()) {
                    throw new IllegalStateException("MythicMobs not ready");
                }
                Object object = plugin.getClass().getMethod("getItemManager", new Class[0]).invoke((Object)plugin, new Object[0]);
                itemStack = (ItemStack)object.getClass().getMethod("getItemStack", String.class).invoke(object, string2);
            } else {
                String string3;
                String string4 = "dungeon-key".equals(string) ? "BMSDungeonGates" : (string3 = "boss-key".equals(string) ? "BMSBossRuns" : null);
                if (string3 == null) {
                    throw new IllegalArgumentException("Unknown item source " + string);
                }
                Plugin plugin = Bukkit.getPluginManager().getPlugin(string3);
                if (plugin == null || !plugin.isEnabled()) {
                    throw new IllegalStateException(string3 + " not ready");
                }
                Method method = plugin.getClass().getDeclaredMethod("key", String.class);
                method.setAccessible(true);
                itemStack = (ItemStack)method.invoke((Object)plugin, string2);
            }
            if (itemStack == null || itemStack.getType().isAir()) {
                throw new IllegalStateException("Item not ready: " + string2);
            }
            itemStack = itemStack.clone();
            itemStack.setAmount(1);
            return itemStack;
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Item factory unavailable: " + configurationSection.getString("id"), reflectiveOperationException);
        }
    }

    private boolean serverKey(ItemStack itemStack) {
        if (itemStack == null || !itemStack.hasItemMeta()) {
            return false;
        }
        PersistentDataContainer persistentDataContainer = itemStack.getItemMeta().getPersistentDataContainer();
        for (NamespacedKey namespacedKey : this.controlledKeyTags) {
            if (!persistentDataContainer.has(namespacedKey, PersistentDataType.STRING)) continue;
            return true;
        }
        return false;
    }

    private void bindExternalRecipes() {
        ConfigurationSection configurationSection = this.getConfig().getConfigurationSection("external-recipes");
        if (configurationSection == null) {
            throw new IllegalStateException("Missing custom recipe sources");
        }
        this.controlledKeyTags.clear();
        for (String string : configurationSection.getKeys(false)) {
            for (String string2 : configurationSection.getConfigurationSection(string).getKeys(false)) {
                ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string + "." + string2);
                ItemStack itemStack = this.externalItem(configurationSection2);
                com.forging999.models.Recipe recipe = this.find(string, string2);
                ItemStack itemStack2 = recipe.getResult();
                itemStack2.setType(itemStack.getType());
                itemStack2.setItemMeta(itemStack.getItemMeta());
                itemStack2.setAmount(1);
                this.require(itemStack2.isSimilar(itemStack), "External item metadata did not copy: " + string2);
                if ("mythic".equals(configurationSection2.getString("source"))) continue;
                this.controlledKeyTags.addAll(itemStack.getItemMeta().getPersistentDataContainer().getKeys());
            }
        }
        this.purgeKeyRecipes();
        this.boundArsenal = this.manager.getRecipeCategory("bms_arsenal");
        if (this.boundArsenal == null) {
            throw new IllegalStateException("Arsenal recipes not ready");
        }
    }

    private void purgeKeyRecipes() {
        ArrayList<NamespacedKey> arrayList = new ArrayList<NamespacedKey>();
        Iterator iterator = Bukkit.recipeIterator();
        while (iterator.hasNext()) {
            Recipe recipe = (Recipe)iterator.next();
            if (!this.serverKey(recipe.getResult()) || !(recipe instanceof Keyed)) continue;
            Keyed keyed = (Keyed)recipe;
            arrayList.add(keyed.getKey());
        }
        arrayList.forEach(Bukkit::removeRecipe);
        if (!arrayList.isEmpty()) {
            this.getLogger().info("Removed " + arrayList.size() + " legacy key crafting recipes; keys remain Forge-only.");
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void preventAutomaticKeys(CrafterCraftEvent crafterCraftEvent) {
        if (this.serverKey(crafterCraftEvent.getResult())) {
            crafterCraftEvent.setCancelled(true);
        }
    }

    private void keyGuardTest(CommandSender commandSender) {
        this.require(this.ensureReady(), "Forge not ready");
        try {
            for (String[] stringArray : new String[][]{{"BMSDungeonGates", "register"}, {"BMSBossRuns", "registerKeys"}}) {
                Plugin plugin = Bukkit.getPluginManager().getPlugin(stringArray[0]);
                Method method = plugin.getClass().getDeclaredMethod(stringArray[1], new Class[0]);
                method.setAccessible(true);
                method.invoke((Object)plugin, new Object[0]);
            }
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Unable to simulate native key recipe registration", reflectiveOperationException);
        }
        commandSender.sendMessage("Re-registered native key recipes to verify automatic cleanup; checking in six seconds.");
        Bukkit.getScheduler().runTaskLater((Plugin)this, () -> {
            Iterator iterator = Bukkit.recipeIterator();
            while (iterator.hasNext()) {
                this.require(!this.serverKey(((Recipe)iterator.next()).getResult()), "Late key recipes were not removed");
            }
            this.getLogger().info("KEY GUARD REGRESSION PASS: native key recipe re-registration cleaned automatically; workbench and automatic crafter guards enabled.");
        }, 120L);
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void preventKeyCraft(PrepareItemCraftEvent prepareItemCraftEvent) {
        if (prepareItemCraftEvent.getRecipe() != null && this.serverKey(prepareItemCraftEvent.getRecipe().getResult())) {
            prepareItemCraftEvent.getInventory().setResult(null);
        }
    }

    private boolean ensureReady() {
        if (this.ready && this.manager.getRecipeCategory("bms_arsenal") != this.boundArsenal) {
            this.ready = false;
            this.refresh();
        }
        return this.ready;
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void protectLoading(InventoryOpenEvent inventoryOpenEvent) {
        String string = ChatColor.stripColor((String)inventoryOpenEvent.getView().getTitle());
        if ((string.equals("Forge") || string.equals("Categories") || string.startsWith("Recipes:")) && !this.ensureReady()) {
            inventoryOpenEvent.setCancelled(true);
            inventoryOpenEvent.getPlayer().sendMessage("\u00a7eThe forge is loading its custom items. Try again shortly.");
        }
    }

    @EventHandler
    public void loaded(ItemsAdderLoadDataEvent itemsAdderLoadDataEvent) {
        this.ready = false;
        Bukkit.getScheduler().runTaskLater((Plugin)this, this::refresh, 2L);
    }

    private String title(Player player) {
        return ChatColor.stripColor((String)player.getOpenInventory().getTitle());
    }

    private int selected(Player player) {
        try {
            return (Integer)this.pending.invoke(null, player);
        }
        catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    static String customId(ItemStack itemStack) {
        if (itemStack == null || itemStack.getType().isAir()) {
            return null;
        }
        CustomStack customStack = CustomStack.byItemStack((ItemStack)itemStack);
        return customStack == null ? null : customStack.getNamespacedID();
    }

    static boolean matches(ItemStack itemStack, ItemStack itemStack2) {
        if (itemStack == null || itemStack.getType().isAir()) {
            return false;
        }
        String string = BMSMineralForge.customId(itemStack);
        String string2 = BMSMineralForge.customId(itemStack2);
        if (string != null || string2 != null) {
            return Objects.equals(string, string2);
        }
        return itemStack.getType() == itemStack2.getType();
    }

    static ItemStack[] cloneContents(ItemStack[] itemStackArray) {
        return (ItemStack[])Arrays.stream(itemStackArray).map(itemStack -> itemStack == null ? null : itemStack.clone()).toArray(ItemStack[]::new);
    }

    static ItemStack[] plan(ItemStack[] itemStackArray, Map<ItemStack, Integer> map) {
        ItemStack[] itemStackArray2 = BMSMineralForge.cloneContents(itemStackArray);
        for (Map.Entry<ItemStack, Integer> entry : map.entrySet()) {
            int n = entry.getValue();
            if (n <= 0) {
                throw new IllegalArgumentException("Invalid ingredient count");
            }
            for (int i = 0; i < itemStackArray2.length && n > 0; ++i) {
                if (!BMSMineralForge.matches(itemStackArray2[i], entry.getKey())) continue;
                int n2 = Math.min(n, itemStackArray2[i].getAmount());
                n -= n2;
                if (n2 == itemStackArray2[i].getAmount()) {
                    itemStackArray2[i] = null;
                    continue;
                }
                itemStackArray2[i].setAmount(itemStackArray2[i].getAmount() - n2);
            }
            if (n <= 0) continue;
            return null;
        }
        return itemStackArray2;
    }

    private static int count(Player player, ItemStack itemStack) {
        int n = 0;
        for (ItemStack itemStack2 : player.getInventory().getStorageContents()) {
            if (!BMSMineralForge.matches(itemStack2, itemStack)) continue;
            n += itemStack2.getAmount();
        }
        return n;
    }

    private String display(String string) {
        return this.getConfig().getString("display-names." + string, string);
    }

    private ItemStack item(String string) {
        CustomStack customStack = CustomStack.getInstance((String)(NS + string));
        if (customStack == null) {
            throw new IllegalStateException("Missing custom item " + string);
        }
        return customStack.getItemStack().clone();
    }

    private ItemStack icon(ItemStack itemStack, String string, List<String> list) {
        ItemMeta itemMeta = itemStack.getItemMeta();
        if (string != null) {
            itemMeta.setDisplayName(string);
        }
        itemMeta.setLore(list);
        itemMeta.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS});
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }

    private void action(Menu menu, int n, Material material, String string, List<String> list, String string2) {
        menu.inventory.setItem(n, this.icon(new ItemStack(material), string, list));
        menu.actions.put(n, string2);
    }

    private com.forging999.models.Recipe find(String string, String string2) {
        RecipeCategory recipeCategory = this.manager.getRecipeCategory(string);
        if (recipeCategory != null) {
            for (com.forging999.models.Recipe recipe : recipeCategory.getRecipes()) {
                if (!recipe.getName().equals(string2)) continue;
                return recipe;
            }
        }
        throw new IllegalArgumentException("Recipe no longer exists");
    }

    private int duration(Player player, com.forging999.models.Recipe recipe) {
        return (int)Math.max(1L, (long)recipe.getTimeInSeconds() * (long)(100 - Math.min(90, this.manager.getTimeReduction(player))) / 100L);
    }

    private ItemStack recipeIcon(Player player, com.forging999.models.Recipe recipe) {
        ItemStack itemStack = recipe.getResult().clone();
        ItemMeta itemMeta = itemStack.getItemMeta();
        ArrayList<Object> arrayList = new ArrayList<Object>();
        if (itemMeta.hasLore()) {
            arrayList.addAll(itemMeta.getLore());
        }
        if (recipe.getName().startsWith("boss_") || recipe.getName().startsWith("dungeon_")) {
            boolean bl = recipe.getName().startsWith("boss_");
            if (bl && itemMeta.hasDisplayName()) {
                itemMeta.setDisplayName(itemMeta.getDisplayName().replaceAll(" Key$", " Boss Key"));
            }
            arrayList.add("");
            arrayList.add((bl ? "\u00a7cBoss Key" : "\u00a7bDungeon Key") + " \u00a78\u2022 \u00a7f" + this.getConfig().getString("key-difficulty." + recipe.getName(), ""));
        }
        arrayList.add("");
        arrayList.add("\u00a76\u00a7lFORGING REQUIREMENTS");
        for (Map.Entry entry : recipe.getIngredients().entrySet()) {
            ItemStack itemStack2 = (ItemStack)entry.getKey();
            ItemMeta itemMeta2 = itemStack2.getItemMeta();
            String string = itemMeta2.hasDisplayName() ? itemMeta2.getDisplayName() : itemStack2.getType().name().replace('_', ' ');
            int n = BMSMineralForge.count(player, itemStack2);
            arrayList.add((n >= (Integer)entry.getValue() ? "\u00a7a" : "\u00a7c") + n + " / " + String.valueOf(entry.getValue()) + " \u00a77" + string);
        }
        arrayList.add("");
        arrayList.add("\u00a77Forge time: \u00a7f" + ForgeManager.formatTime((int)this.duration(player, recipe)));
        arrayList.add("\u00a77Lava fuel: \u00a7f" + recipe.getFuelCost() + " mb");
        if (recipe.getName().startsWith("repair_")) {
            arrayList.add("\u00a77Repairs custom equipment in an anvil.");
            arrayList.add("\u00a77Damaged item LEFT; matching kit RIGHT.");
            arrayList.add("\u00a77One kit restores full durability; costs 5 XP levels.");
        } else if (Objects.toString(BMSMineralForge.customId(itemStack), "").startsWith("playbox_custom_crops:")) {
            arrayList.add("\u00a77Tier II/III consume the listed lower-tier fertilizer.");
            arrayList.add("\u00a77Makes one fertilizer; apply before planting.");
        } else if (recipe.getName().startsWith("arsenal_") || recipe.getName().startsWith("dungeon_") || recipe.getName().startsWith("boss_")) {
            arrayList.add("\u00a77Creates the original functional item.");
            arrayList.add("\u00a77All listed materials are consumed.");
        } else {
            arrayList.add("\u00a77Keep upgrade equipment in your inventory.");
            arrayList.add("\u00a77Previous equipment is consumed.");
            arrayList.add("\u00a77Existing enchantments are not carried over.");
        }
        arrayList.add("\u00a7eClick to review and confirm");
        itemMeta.setLore(arrayList);
        itemMeta.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS});
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }

    private void show(Player player, String string, String string2, int n) {
        if (!this.ensureReady()) {
            player.sendMessage("\u00a7eThe forge is loading its recipes. Try again shortly.");
            return;
        }
        Object object = string;
        int n2 = -1;
        switch (((String)object).hashCode()) {
            case 3506402: {
                if (!((String)object).equals("root")) break;
                n2 = 0;
                break;
            }
            case 110357201: {
                if (!((String)object).equals("tiers")) break;
                n2 = 1;
                break;
            }
            case 1171085658: {
                if (!((String)object).equals("components-tiers")) break;
                n2 = 2;
                break;
            }
            case 140442644: {
                if (!((String)object).equals("repair-groups")) break;
                n2 = 3;
                break;
            }
            case 1094177414: {
                if (!((String)object).equals("repairs")) break;
                n2 = 4;
                break;
            }
            case 1076356494: {
                if (!((String)object).equals("equipment")) break;
                n2 = 5;
                break;
            }
            case -447446250: {
                if (!((String)object).equals("components")) break;
                n2 = 6;
                break;
            }
            case 951117504: {
                if (!((String)object).equals("confirm")) break;
                n2 = 7;
                break;
            }
            case 1028976881: {
                if (!((String)object).equals("fertilizers")) break;
                n2 = 8;
                break;
            }
            case -710250908: {
                if (!((String)object).equals("custom-items")) break;
                n2 = 9;
                break;
            }
            case 1219004299: {
                if (!((String)object).equals("key-types")) break;
                n2 = 10;
                break;
            }
            case 555704345: {
                if (!((String)object).equals("catalog")) break;
                n2 = 11;
            }
        }
        Object object2 = switch (n2) {
            case 0 -> "Forging Recipes";
            case 1 -> "Armor & Weapons";
            case 2 -> "Forging Components";
            case 3 -> "Repair Components";
            case 4 -> "Repair Components: " + string2;
            case 5 -> this.display(string2) + " Equipment";
            case 6 -> this.display(string2) + " Components";
            case 7 -> "Confirm Forging";
            case 8 -> "Crop Fertilizers";
            case 9 -> "Custom Items";
            case 10 -> "Dungeon & Boss Keys";
            case 11 -> {
                if (string2.equals("dungeon-keys")) {
                    yield "Dungeon Keys";
                }
                if (string2.equals("boss-keys")) {
                    yield "Boss Keys";
                }
                yield "Ascendant Arsenal";
            }
            default -> "Other Recipes";
        };
        object = new Menu(player, string, string2, n);
        ((Menu)object).inventory = Bukkit.createInventory((InventoryHolder)object, (int)54, (String)("\u00a78" + (String)object2));
        for (n2 = 0; n2 < 54; ++n2) {
            ((Menu)object).inventory.setItem(n2, this.icon(new ItemStack(Material.BLACK_STAINED_GLASS_PANE), " ", List.of()));
        }
        this.action((Menu)object, 49, Material.ANVIL, "\u00a7eBack to Forge", List.of("\u00a77Slots, fuel and completed items"), "forge");
        if (string.equals("root")) {
            this.action((Menu)object, 20, Material.NETHERITE_CHESTPLATE, "\u00a76\u00a7lArmor & Weapons", List.of("\u00a7bMythril \u00a77\u2192 \u00a7fArgent \u00a77\u2192 \u00a7aMalachite", "\u00a77Armor, weapons and tools"), "tiers");
            this.action((Menu)object, 24, Material.IRON_NUGGET, "\u00a76\u00a7lForging Components", List.of("\u00a77Reinforced plates, tool cores and bindings"), "components-tiers");
            this.action((Menu)object, 40, Material.WHEAT, "\u00a7a\u00a7lCrop Fertilizers", List.of("\u00a77Quality, moisture, growth, variation and yield", "\u00a77All three tiers \u2014 crafted in the forge"), "fertilizers");
            this.action((Menu)object, 22, Material.NETHER_STAR, "\u00a7d\u00a7lCustom Items", List.of("\u00a77Dungeon and boss keys", "\u00a77Ascendant Arsenal class weapons"), "custom-items");
        } else if (string.equals("tiers") || string.equals("components-tiers")) {
            for (n2 = 0; n2 < TYPES.length; ++n2) {
                String string3 = TYPES[n2];
                int n3 = 20 + n2 * 2;
                String string4 = string.equals("tiers") ? "equipment:" : "components:";
                ArrayList<CallSite> arrayList = new ArrayList<CallSite>(List.of("\u00a77Tier " + (n2 + 1), "\u00a77Full-set armor: \u00a7f" + (int)Math.min(this.armorCap, (double)ARMOR[n2]), "\u00a77Full-set toughness: \u00a7f" + TOUGHNESS[n2], "\u00a77Knockback resistance: \u00a7f" + KNOCKBACK[n2] + "%"));
                if ((double)ARMOR[n2] > this.armorCap) {
                    arrayList.add((CallSite)((Object)"\u00a78Reaches the server's armor cap."));
                }
                arrayList.add((CallSite)((Object)"\u00a7eClick to browse"));
                ((Menu)object).inventory.setItem(n3, this.icon(this.item(string3 + (string.equals("tiers") ? "_chestplate" : "_plate")), "\u00a76\u00a7l" + this.display(string3), arrayList));
                ((Menu)object).actions.put(n3, string4 + string3);
            }
            if (string.equals("components-tiers")) {
                this.action((Menu)object, 40, Material.ANVIL, "\u00a7b\u00a7lRepair Components", List.of("\u00a77Mineral equipment, crate gear and class weapons", "\u00a77Forge dedicated restoration kits"), "repair-groups");
            }
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "root");
        } else if (string.equals("equipment") || string.equals("components")) {
            int[] nArray;
            Object object3 = string.equals("equipment") ? "bms_" + string2 : "bms_components";
            List list = this.manager.getRecipeCategory((String)object3).getRecipes();
            if (string.equals("equipment")) {
                int[] nArray2 = new int[9];
                nArray2[0] = 10;
                nArray2[1] = 12;
                nArray2[2] = 14;
                nArray2[3] = 16;
                nArray2[4] = 28;
                nArray2[5] = 30;
                nArray2[6] = 31;
                nArray2[7] = 32;
                nArray = nArray2;
                nArray2[8] = 34;
            } else {
                int[] nArray3 = new int[3];
                nArray3[0] = 20;
                nArray3[1] = 24;
                nArray = nArray3;
                nArray3[2] = 31;
            }
            int[] nArray4 = nArray;
            int n4 = 0;
            for (com.forging999.models.Recipe recipe : list) {
                if (string.equals("components") && !recipe.getName().startsWith(string2 + "_") && !recipe.getName().equals("reinforced_binding")) continue;
                int n5 = nArray4[n4++];
                ((Menu)object).inventory.setItem(n5, this.recipeIcon(player, recipe));
                ((Menu)object).actions.put(n5, "confirm:" + (String)object3 + "/" + recipe.getName());
            }
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), string.equals("equipment") ? "tiers" : "components-tiers");
        } else if (string.equals("repair-groups")) {
            this.action((Menu)object, 20, Material.DIAMOND_CHESTPLATE, "\u00a7b\u00a7lMineral Equipment", List.of("\u00a77Shared armor kit and shared weapon/tool kit", "\u00a77Mythril, Argent and Malachite"), "repairs:mineral");
            this.action((Menu)object, 24, Material.ENDER_CHEST, "\u00a76\u00a7lCrate Equipment", List.of("\u00a77Separate armor and weapon/tool restoration kits"), "repairs:crates");
            this.action((Menu)object, 30, Material.NETHERITE_SWORD, "\u00a7d\u00a7lClass Weapons", List.of("\u00a77Six individual restoration sigils"), "repairs:classes");
            this.action((Menu)object, 32, Material.IRON_PICKAXE, "\u00a7a\u00a7lOther Custom Equipment", List.of("\u00a77Blacksmith gear, Yone and other custom items"), "repairs:other");
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "components-tiers");
        } else if (string.equals("repairs")) {
            int[] nArray = new int[]{20, 22, 24, 29, 31, 33};
            int n6 = 0;
            for (com.forging999.models.Recipe recipe : this.manager.getRecipeCategory("bms_repair_" + string2).getRecipes()) {
                int n7 = nArray[n6++];
                ((Menu)object).inventory.setItem(n7, this.recipeIcon(player, recipe));
                ((Menu)object).actions.put(n7, "confirm:bms_repair_" + string2 + "/" + recipe.getName());
            }
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "repair-groups");
        } else if (string.equals("custom-items")) {
            this.action((Menu)object, 20, Material.TRIPWIRE_HOOK, "\u00a7b\u00a7lDungeon & Boss Keys", List.of("\u00a77Three dungeons and six boss challenges", "\u00a77Choose Dungeon Keys or Boss Keys"), "key-types");
            this.action((Menu)object, 24, Material.NETHERITE_SWORD, "\u00a7d\u00a7lAscendant Arsenal", List.of("\u00a77Six Awakened class weapons", "\u00a77Mixed minerals, forged cores and themed drops", "\u00a77Preset recipes \u2014 future ingredients may change"), "catalog:bms_arsenal");
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "root");
        } else if (string.equals("key-types")) {
            this.action((Menu)object, 20, Material.TRIPWIRE_HOOK, "\u00a7b\u00a7lDungeon Keys", List.of("\u00a77Snowcloak \u2014 " + this.getConfig().getString("key-difficulty.dungeon_snowcloak", "Medium") + ", 30 minutes", "\u00a77Shaldorn Keep \u2014 " + this.getConfig().getString("key-difficulty.dungeon_shaldornkeep", "Medium") + ", 30 minutes", "\u00a77Hellz \u2014 " + this.getConfig().getString("key-difficulty.dungeon_hellz", "Hard") + ", 1 hour"), "catalog:dungeon-keys");
            this.action((Menu)object, 24, Material.ENDER_EYE, "\u00a7c\u00a7lBoss Keys", List.of("\u00a77Six individual boss challenge keys", "\u00a77Standard: 30 minutes", "\u00a77Challenging: 45 minutes"), "catalog:boss-keys");
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "custom-items");
        } else if (string.equals("catalog")) {
            int[] nArray;
            String string5;
            n2 = string2.equals("dungeon-keys") ? 1 : 0;
            boolean bl = string2.equals("boss-keys");
            boolean bl2 = n2 != 0 || bl;
            String string6 = string5 = bl2 ? "bms_keys" : string2;
            if (n2 != 0) {
                int[] nArray5 = new int[3];
                nArray5[0] = 20;
                nArray5[1] = 22;
                nArray = nArray5;
                nArray5[2] = 24;
            } else {
                int[] nArray6 = new int[6];
                nArray6[0] = 20;
                nArray6[1] = 22;
                nArray6[2] = 24;
                nArray6[3] = 29;
                nArray6[4] = 31;
                nArray = nArray6;
                nArray6[5] = 33;
            }
            int[] nArray7 = nArray;
            int n8 = 0;
            for (com.forging999.models.Recipe recipe : this.manager.getRecipeCategory(string5).getRecipes()) {
                if (bl2 && !recipe.getName().startsWith(n2 != 0 ? "dungeon_" : "boss_")) continue;
                int n9 = nArray7[n8++];
                ((Menu)object).inventory.setItem(n9, this.recipeIcon(player, recipe));
                ((Menu)object).actions.put(n9, "confirm:" + string5 + "/" + recipe.getName());
            }
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), bl2 ? "key-types" : "custom-items");
        } else if (string.equals("fertilizers")) {
            int[] nArray = new int[]{9, 11, 13, 15, 17, 18, 20, 22, 24, 26, 27, 29, 31, 33, 35};
            int n10 = 0;
            for (com.forging999.models.Recipe recipe : this.manager.getRecipeCategory("bms_fertilizers").getRecipes()) {
                int n11 = nArray[n10++];
                ((Menu)object).inventory.setItem(n11, this.recipeIcon(player, recipe));
                ((Menu)object).actions.put(n11, "confirm:bms_fertilizers/" + recipe.getName());
            }
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "root");
        } else if (string.equals("other")) {
            n2 = 0;
            for (RecipeCategory recipeCategory : this.manager.getRecipeCategories()) {
                if (recipeCategory.getName().startsWith("bms_")) continue;
                int n12 = 10 + n2++;
                ((Menu)object).inventory.setItem(n12, this.icon(recipeCategory.getIcon().clone(), "\u00a7e" + recipeCategory.getDisplayName(), List.of("\u00a77" + recipeCategory.getRecipes().size() + " recipes", "\u00a7eClick to browse")));
                ((Menu)object).actions.put(n12, "legacy:" + recipeCategory.getName());
            }
            this.action((Menu)object, 45, Material.ARROW, "\u00a7eBack", List.of(), "root");
        } else if (string.equals("confirm")) {
            String[] stringArray = string2.split("/", 2);
            com.forging999.models.Recipe recipe = this.find(stringArray[0], stringArray[1]);
            ((Menu)object).inventory.setItem(13, this.recipeIcon(player, recipe));
            this.action((Menu)object, 30, Material.LIME_CONCRETE, "\u00a7a\u00a7lStart Forging", List.of("\u00a77Consumes the listed ingredients and fuel.", "\u00a77The result is claimed from your forge."), "start:" + string2);
            this.action((Menu)object, 32, Material.RED_CONCRETE, "\u00a7cCancel", List.of("\u00a77Return without spending materials"), (String)(stringArray[0].startsWith("bms_repair_") ? "repairs:" + stringArray[0].substring(11) : (stringArray[0].equals("bms_keys") ? "catalog:" + (stringArray[1].startsWith("dungeon_") ? "dungeon-keys" : "boss-keys") : (stringArray[0].equals("bms_arsenal") ? "catalog:bms_arsenal" : (stringArray[0].equals("bms_fertilizers") ? "fertilizers" : (stringArray[0].equals("bms_components") ? "components:" + (stringArray[1].equals("reinforced_binding") ? "mythril" : stringArray[1].split("_")[0]) : "equipment:" + stringArray[0].substring(4)))))));
        }
        player.openInventory(((Menu)object).inventory);
    }

    private void execute(Player player, Menu menu, String string) {
        String string2;
        if (player.getOpenInventory().getTopInventory() != menu.inventory) {
            return;
        }
        if (string.equals("forge")) {
            ForgeGUI.clearPendingSelection((Player)player);
            ForgeGUI.openForgeInterface((Player)player);
            return;
        }
        int n = string.indexOf(58);
        String string3 = n < 0 ? string : string.substring(0, n);
        String string4 = string2 = n < 0 ? "" : string.substring(n + 1);
        if (string3.equals("legacy")) {
            try {
                this.legacy.invoke(null, player, string2);
            }
            catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return;
        }
        if (string3.equals("start")) {
            this.start(player, menu.slot, string2);
            return;
        }
        this.show(player, string3, string2, menu.slot);
    }

    private void start(Player player, int n, String string) {
        if (!this.ensureReady()) {
            player.sendMessage("\u00a7eThe forge is loading its custom items.");
            return;
        }
        String[] stringArray = string.split("/", 2);
        com.forging999.models.Recipe recipe = this.find(stringArray[0], stringArray[1]);
        PlayerForgeData playerForgeData = this.manager.getPlayerData(player);
        int n2 = n;
        if (n2 < 0) {
            for (int i = 0; i < this.manager.getAvailableSlots(player); ++i) {
                if (playerForgeData.getActiveRecipe(i) != null) continue;
                n2 = i;
                break;
            }
        }
        if (n2 < 0 || n2 >= this.manager.getAvailableSlots(player) || playerForgeData.getActiveRecipe(n2) != null) {
            player.sendMessage("\u00a7cNo selected forge slot is available.");
            ForgeGUI.openForgeInterface((Player)player);
            return;
        }
        ItemStack[] itemStackArray = BMSMineralForge.cloneContents(player.getInventory().getStorageContents());
        ItemStack[] itemStackArray2 = BMSMineralForge.plan(itemStackArray, recipe.getIngredients());
        if (itemStackArray2 == null) {
            player.sendMessage("\u00a7cYou are missing forging ingredients. Nothing was spent.");
            this.show(player, "confirm", string, n2);
            return;
        }
        int n3 = this.manager.getFuelAmount(player);
        if (n3 < recipe.getFuelCost()) {
            player.sendMessage("\u00a7cNot enough lava fuel. Nothing was spent.");
            return;
        }
        try {
            if (!this.manager.consumeFuel(player, recipe.getFuelCost())) {
                return;
            }
            player.getInventory().setStorageContents(itemStackArray2);
            playerForgeData.setActiveRecipe(n2, recipe, stringArray[0], System.currentTimeMillis(), this.duration(player, recipe));
            this.manager.savePlayerData(player);
            player.saveData();
        }
        catch (Exception exception) {
            player.getInventory().setStorageContents(itemStackArray);
            playerForgeData.setFuelAmount(n3);
            playerForgeData.clearActiveRecipe(n2);
            this.manager.savePlayerData(player);
            throw new IllegalStateException("Rolled back failed forging transaction", exception);
        }
        ForgeGUI.clearPendingSelection((Player)player);
        player.sendMessage("\u00a7aForging started. Your item will be ready in \u00a7f" + ForgeManager.formatTime((int)this.duration(player, recipe)) + "\u00a7a.");
        ForgeGUI.openForgeInterface((Player)player);
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void tracking(InventoryClickEvent inventoryClickEvent) {
        Player player;
        HumanEntity humanEntity = inventoryClickEvent.getWhoClicked();
        if (humanEntity instanceof Player && (this.title(player = (Player)humanEntity).equals("Forge") || this.title(player).startsWith("Recipes:"))) {
            this.expectedCategories.put(player.getUniqueId(), System.currentTimeMillis() + 3000L);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void opened(InventoryOpenEvent inventoryOpenEvent) {
        Object object = inventoryOpenEvent.getPlayer();
        if (!(object instanceof Player)) {
            return;
        }
        Player player = (Player)object;
        object = ChatColor.stripColor((String)inventoryOpenEvent.getView().getTitle());
        if (((String)object).equals("Categories") && (this.expectedCategories.getOrDefault(player.getUniqueId(), 0L) >= System.currentTimeMillis() || this.selected(player) >= 0)) {
            inventoryOpenEvent.setCancelled(true);
            int n = this.selected(player);
            this.expectedCategories.remove(player.getUniqueId());
            Bukkit.getScheduler().runTask((Plugin)this, () -> this.show(player, "root", "", n));
        } else if (((String)object).startsWith("Recipes: bms_")) {
            inventoryOpenEvent.setCancelled(true);
            int n = this.selected(player);
            String string = ((String)object).substring("Recipes: ".length());
            Bukkit.getScheduler().runTask((Plugin)this, () -> this.show(player, string.startsWith("bms_repair_") ? "repairs" : (string.equals("bms_keys") ? "key-types" : (string.equals("bms_arsenal") ? "catalog" : (string.equals("bms_fertilizers") ? "fertilizers" : (string.equals("bms_components") ? "components-tiers" : "equipment")))), string.startsWith("bms_repair_") ? string.substring(11) : (string.equals("bms_arsenal") ? string : (string.equals("bms_keys") || string.equals("bms_components") || string.equals("bms_fertilizers") ? "" : string.substring(4))), n));
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void clicked(InventoryClickEvent inventoryClickEvent) {
        Player player;
        Object object;
        block6: {
            block5: {
                object = inventoryClickEvent.getWhoClicked();
                if (!(object instanceof Player)) break block5;
                player = (Player)object;
                object = inventoryClickEvent.getView().getTopInventory().getHolder();
                if (object instanceof Menu) break block6;
            }
            return;
        }
        Menu menu = (Menu)object;
        inventoryClickEvent.setCancelled(true);
        if (!menu.owner.equals(player.getUniqueId()) || inventoryClickEvent.getRawSlot() < 0 || inventoryClickEvent.getRawSlot() >= 54) {
            return;
        }
        object = menu.actions.get(inventoryClickEvent.getRawSlot());
        if (object != null) {
            Bukkit.getScheduler().runTask((Plugin)this, () -> this.lambda$clicked$0(player, menu, (String)object));
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void drag(InventoryDragEvent inventoryDragEvent) {
        String string = ChatColor.stripColor((String)inventoryDragEvent.getView().getTitle());
        if (inventoryDragEvent.getView().getTopInventory().getHolder() instanceof Menu || string.equals("Forge") || string.equals("Categories") || string.startsWith("Recipes:")) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    static int oreTier(String string) {
        if (string == null || !string.startsWith(NS)) {
            return -1;
        }
        String string2 = string.substring(NS.length());
        for (int i = 0; i < TYPES.length; ++i) {
            if (!string2.equals(TYPES[i] + "_ore") && !string2.equals(TYPES[i] + "_ore_deepslate")) continue;
            return i;
        }
        return -1;
    }

    static boolean mineAllowed(int n, ItemStack itemStack) {
        if (itemStack == null) {
            return false;
        }
        String string = BMSMineralForge.customId(itemStack);
        if (string != null) {
            for (int i = 0; i < TYPES.length; ++i) {
                if (!string.equals(NS + TYPES[i] + "_pickaxe")) continue;
                return n == 0 || n == 1 || i >= 1;
            }
            return false;
        }
        return n == 0 && (itemStack.getType() == Material.DIAMOND_PICKAXE || itemStack.getType() == Material.NETHERITE_PICKAXE) || n == 1 && itemStack.getType() == Material.NETHERITE_PICKAXE;
    }

    private boolean blocked(Player player, String string) {
        int n = BMSMineralForge.oreTier(string);
        if (n < 0 || player.getGameMode() == GameMode.CREATIVE) {
            return false;
        }
        if (BMSMineralForge.mineAllowed(n, player.getInventory().getItemInMainHand())) {
            return false;
        }
        player.sendActionBar(n == 0 ? "\u00a7cRequires Diamond, Netherite or a mineral pickaxe." : (n == 1 ? "\u00a7cRequires Netherite, Mythril, Argent or Malachite pickaxe." : "\u00a7cRequires an Argent or Malachite pickaxe."));
        return true;
    }

    private String blockId(Block block) {
        CustomBlock customBlock = CustomBlock.byAlreadyPlaced((Block)block);
        return customBlock == null ? null : customBlock.getNamespacedID();
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=true)
    public void damage(BlockDamageEvent blockDamageEvent) {
        if (this.blocked(blockDamageEvent.getPlayer(), this.blockId(blockDamageEvent.getBlock()))) {
            blockDamageEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=true)
    public void broken(BlockBreakEvent blockBreakEvent) {
        if (this.blocked(blockBreakEvent.getPlayer(), this.blockId(blockBreakEvent.getBlock()))) {
            blockBreakEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=true)
    public void customBroken(CustomBlockBreakEvent customBlockBreakEvent) {
        if (this.blocked(customBlockBreakEvent.getPlayer(), customBlockBreakEvent.getNamespacedID())) {
            customBlockBreakEvent.setCancelled(true);
        }
    }

    private void require(boolean bl, String string) {
        if (!bl) {
            throw new IllegalStateException(string);
        }
    }

    private void testClick(Player player, int n) {
        Bukkit.getPluginManager().callEvent((Event)new InventoryClickEvent(player.getOpenInventory(), InventoryType.SlotType.CONTAINER, n, ClickType.LEFT, InventoryAction.PICKUP_ALL));
    }

    private void uiTest(Player player) {
        ForgeGUI.openForgeInterface((Player)player);
        this.testClick(player, 53);
        Bukkit.getScheduler().runTaskLater((Plugin)this, () -> this.lambda$uiTest$0(player), 2L);
    }

    private void customItemsUiTest(Player player) {
        String[][] stringArray = new String[][]{{"root", "", "5", "22"}, {"custom-items", "", "4", "20"}, {"key-types", "", "4", "20"}, {"catalog", "dungeon-keys", "5", "20"}, {"confirm", "bms_keys/dungeon_snowcloak", "3", "32"}, {"catalog", "dungeon-keys", "5", "45"}, {"key-types", "", "4", "24"}, {"catalog", "boss-keys", "8", "20"}, {"confirm", "bms_keys/boss_soul_knight", "3", "32"}, {"catalog", "boss-keys", "8", "45"}, {"key-types", "", "4", "45"}, {"custom-items", "", "4", "24"}, {"catalog", "bms_arsenal", "8", "20"}, {"confirm", "bms_arsenal/arsenal_assassin", "3", "32"}, {"catalog", "bms_arsenal", "8", "-1"}};
        this.show(player, "root", "", -1);
        this.keyUiStep(player, stringArray, 0);
    }

    /*
     * Unable to fully structure code
     */
    private void keyUiStep(Player var1_1, String[][] var2_2, int var3_3) {
        var4_4 = var2_2[var3_3];
        var6_5 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var6_5 instanceof Menu)) ** GOTO lbl-1000
        var5_6 = (Menu)var6_5;
        if (var5_6.kind.equals(var4_4[0]) && var5_6.arg.equals(var4_4[1]) && var5_6.actions.size() == Integer.parseInt(var4_4[2])) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Key submenu navigation failed at step " + var3_3);
        var5_7 = Integer.parseInt(var4_4[3]);
        if (var5_7 >= 0) {
            this.testClick(var1_1, var5_7);
            Bukkit.getScheduler().runTaskLater((Plugin)this, (Runnable)LambdaMetafactory.metafactory(null, null, null, ()V, lambda$keyUiStep$0(org.bukkit.entity.Player java.lang.String[][] int ), ()V)((BMSMineralForge)this, (Player)var1_1, (String[][])var2_2, (int)var3_3), 2L);
        } else {
            this.getLogger().info("KEY SUBCATEGORY UI TEST PASS: dungeon/boss split, 3 dungeon keys, 6 boss keys, confirmations/cancel/back and six unchanged weapons. No materials or fuel spent.");
            this.show(var1_1, "key-types", "", -1);
        }
    }

    private int lavaBucketUnit() {
        try {
            return (Integer)this.manager.getClass().getMethod("getLavaBucketFuel", new Class[0]).invoke((Object)this.manager, new Object[0]);
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Configured lava refill method unavailable", reflectiveOperationException);
        }
    }

    private void fuelSelfTest(CommandSender commandSender) {
        int n = this.lavaBucketUnit();
        this.require(n == Forging999Plugin.getInstance().getConfig().getInt("forge_settings.lava_bucket_fuel", 500) && n > 0, "Lava bucket unit does not match configuration");
        try {
            for (String string : List.of("bmsFuelAddedMessage", "bmsFuelBucketInfo")) {
                Method method = ForgeGUI.class.getDeclaredMethod(string, new Class[0]);
                method.setAccessible(true);
                this.require(((String)method.invoke(null, new Object[0])).contains(n + "mb"), "Refill UI text mismatch");
            }
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Refill UI patch unavailable", reflectiveOperationException);
        }
        commandSender.sendMessage("Fuel self-test PASS: " + n + "mb per lava bucket; refill message and tooltip match live configuration.");
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void fuelRefillTest(CommandSender commandSender, Player player) {
        if (!this.title(player).equals("Forge") && !(player.getOpenInventory().getTopInventory().getHolder() instanceof Menu)) {
            commandSender.sendMessage("Fuel click test skipped: player is not currently viewing Forge.");
            return;
        }
        PlayerForgeData playerForgeData = this.manager.getPlayerData(player);
        int n = playerForgeData.getFuelAmount();
        int n2 = player.getInventory().getHeldItemSlot();
        Inventory inventory = player.getOpenInventory().getTopInventory();
        boolean bl = inventory.getHolder() instanceof Menu;
        ItemStack[] itemStackArray = BMSMineralForge.cloneContents(player.getInventory().getContents());
        ItemStack itemStack = player.getItemOnCursor().clone();
        int n3 = this.lavaBucketUnit();
        boolean bl2 = false;
        try {
            player.setItemOnCursor(new ItemStack(Material.AIR));
            ForgeGUI.openForgeInterface((Player)player);
            player.setItemOnCursor(new ItemStack(Material.LAVA_BUCKET));
            this.testClick(player, 49);
            this.require(playerForgeData.getFuelAmount() == n + n3, "Cursor refill credited wrong amount");
            this.require(player.getItemOnCursor().getType() == Material.BUCKET, "Cursor refill did not return empty bucket");
            player.setItemOnCursor(new ItemStack(Material.AIR));
            player.getInventory().setItemInMainHand(new ItemStack(Material.LAVA_BUCKET));
            ForgeGUI.openForgeInterface((Player)player);
            this.testClick(player, 49);
            this.require(playerForgeData.getFuelAmount() == n + 2 * n3, "Main-hand refill credited wrong amount");
            this.require(player.getInventory().getItemInMainHand().getType() == Material.BUCKET, "Main-hand refill did not return empty bucket");
            bl2 = true;
        }
        finally {
            player.setItemOnCursor(new ItemStack(Material.AIR));
            player.getInventory().setContents(itemStackArray);
            player.getInventory().setHeldItemSlot(n2);
            playerForgeData.setFuelAmount(n);
            this.manager.savePlayerData(player);
            if (bl) {
                player.openInventory(inventory);
            } else {
                ForgeGUI.openForgeInterface((Player)player);
            }
            player.setItemOnCursor(itemStack);
            player.saveData();
        }
        if (bl2) {
            String string = "FUEL REFILL UI TEST PASS: cursor and main hand each credit " + n3 + "mb and return empty buckets; original inventory, cursor and fuel restored.";
            commandSender.sendMessage(string);
            this.getLogger().info(string);
        }
    }

    private void customItemsSelfTest(CommandSender commandSender) {
        Object object;
        String string3;
        this.require(this.ensureReady(), "Custom forge not ready");
        this.require(this.manager.getRecipeCategory("bms_keys").getRecipes().size() == 9, "Nine keys required");
        this.require(this.manager.getRecipeCategory("bms_arsenal").getRecipes().size() == 6, "Six class weapons required");
        ConfigurationSection configurationSection = this.getConfig().getConfigurationSection("external-recipes");
        int n = 0;
        for (String string2 : configurationSection.getKeys(false)) {
            for (String string3 : configurationSection.getConfigurationSection(string2).getKeys(false)) {
                object = this.find(string2, string3);
                ItemStack itemStack = this.externalItem(configurationSection.getConfigurationSection(string2 + "." + string3));
                this.require(object.getResult().isSimilar(itemStack), "Result differs from original factory: " + string3);
                this.require(object.getResult().getAmount() == 1, "Single-item output required");
                if (string2.equals("bms_arsenal")) {
                    for (String string4 : TYPES) {
                        int n2 = object.getIngredients().entrySet().stream().filter(entry -> (NS + string4 + "_block").equals(BMSMineralForge.customId((ItemStack)entry.getKey()))).mapToInt(Map.Entry::getValue).sum();
                        this.require(n2 == 384, "Mixed block requirement missing");
                        int n3 = object.getIngredients().entrySet().stream().filter(entry -> (NS + string4 + "_tool_core").equals(BMSMineralForge.customId((ItemStack)entry.getKey()))).mapToInt(Map.Entry::getValue).sum();
                        this.require(n3 == 8, "Forged core requirement missing");
                    }
                    this.require(object.getTimeInSeconds() == this.getConfig().getInt("preset-weapon-time-seconds", 21600), "Weapon timer differs from configured preset");
                } else {
                    this.require(this.serverKey(object.getResult()), "Key recognition data missing");
                }
                ++n;
            }
        }
        int n4 = 0;
        int n5 = 0;
        for (String string3 : this.manager.getRecipeCategory("bms_keys").getRecipes()) {
            this.require(string3.getTimeInSeconds() == this.getConfig().getInt("key-times-seconds." + string3.getName()), "Key timer mismatch: " + string3.getName());
            for (ItemStack itemStack : string3.getIngredients().keySet()) {
                this.require(BMSMineralForge.customId(itemStack) == null, "Key requires a custom mineral/component");
            }
            if (!string3.getName().startsWith("boss_")) continue;
            if (string3.getTimeInSeconds() == 1800) {
                ++n4;
                continue;
            }
            if (string3.getTimeInSeconds() != 2700) continue;
            ++n5;
        }
        this.require(this.getConfig().getString("key-difficulty.dungeon_snowcloak").equals("Medium") && this.getConfig().getString("key-difficulty.dungeon_shaldornkeep").equals("Medium"), "Both regular dungeon keys must be Medium");
        com.forging999.models.Recipe recipe = this.find("bms_keys", "dungeon_snowcloak");
        string3 = this.find("bms_keys", "dungeon_shaldornkeep");
        this.require(recipe.getIngredients().equals(string3.getIngredients()) && recipe.getFuelCost() == string3.getFuelCost() && recipe.getTimeInSeconds() == string3.getTimeInSeconds(), "Medium dungeon key costs must match");
        this.require(n4 == 3 && n5 == 3, "Three 30-minute and three 45-minute boss keys required");
        this.require(this.find("bms_keys", "dungeon_snowcloak").getTimeInSeconds() == 1800 && this.find("bms_keys", "dungeon_shaldornkeep").getTimeInSeconds() == 1800 && this.find("bms_keys", "dungeon_hellz").getTimeInSeconds() == 3600, "Dungeon difficulty timers incorrect");
        object = Bukkit.recipeIterator();
        while (object.hasNext()) {
            this.require(!this.serverKey(((Recipe)object.next()).getResult()), "Workbench key bypass remains");
        }
        commandSender.sendMessage("Custom items self-test PASS: " + n + " original factory outputs; 9 functional keys; 6 Mythic class weapons; mixed-mineral/core grind; no workbench key recipes.");
    }

    private void fertilizerSelfTest(CommandSender commandSender) {
        RecipeCategory recipeCategory = this.manager.getRecipeCategory("bms_fertilizers");
        this.require(recipeCategory != null && recipeCategory.getRecipes().size() == 15, "15 fertilizer recipes required");
        HashSet<String> hashSet = new HashSet<String>();
        for (com.forging999.models.Recipe recipe : recipeCategory.getRecipes()) {
            String string = BMSMineralForge.customId(recipe.getResult());
            this.require(string != null && string.equals("playbox_custom_crops:" + recipe.getName()), "Fertilizer result mismatch");
            this.require(recipe.getResult().getAmount() == 1, "Single-item forge output required");
            hashSet.add(string);
            int n = Integer.parseInt(recipe.getName().substring(recipe.getName().lastIndexOf(95) + 1));
            if (n <= 1) continue;
            String string2 = string.substring(0, string.length() - 1) + (n - 1);
            Map.Entry entry2 = recipe.getIngredients().entrySet().stream().filter(entry -> string2.equals(BMSMineralForge.customId((ItemStack)entry.getKey()))).findFirst().orElseThrow();
            this.require((Integer)entry2.getValue() == 2, "Two previous-tier fertilizers required");
            ItemStack[] itemStackArray = new ItemStack[36];
            ItemStack itemStack = ((ItemStack)entry2.getKey()).clone();
            itemStack.setAmount(1);
            itemStackArray[0] = itemStack;
            this.require(BMSMineralForge.plan(itemStackArray, Map.of((ItemStack)entry2.getKey(), 2)) == null, "Insufficient fertilizer accepted");
            itemStack.setAmount(2);
            this.require(BMSMineralForge.plan(itemStackArray, Map.of((ItemStack)entry2.getKey(), 2)) != null, "Previous-tier fertilizer rejected");
            this.require(BMSMineralForge.plan(new ItemStack[]{new ItemStack(Material.PAPER, 2)}, Map.of((ItemStack)entry2.getKey(), 2)) == null, "Paper bypassed fertilizer ingredient");
        }
        Iterator iterator = Bukkit.recipeIterator();
        while (iterator.hasNext()) {
            com.forging999.models.Recipe recipe;
            recipe = (Recipe)iterator.next();
            this.require(!hashSet.contains(BMSMineralForge.customId(recipe.getResult())), "Fertilizer crafting-table bypass remains");
        }
        commandSender.sendMessage("Fertilizer self-test PASS: 15 exact custom-item outputs, tier progression, missing/plain-item checks; no normal crafting recipes.");
    }

    private void fertilizerUiTest(Player player) {
        this.show(player, "root", "", -1);
        this.testClick(player, 40);
        Bukkit.getScheduler().runTaskLater((Plugin)this, () -> this.lambda$fertilizerUiTest$0(player), 2L);
    }

    private void selfTest(CommandSender commandSender) {
        ItemStack[] itemStackArray2;
        int n = 0;
        for (ItemStack[] itemStackArray2 : TYPES) {
            RecipeCategory recipeCategory = this.manager.getRecipeCategory("bms_" + (String)itemStackArray2);
            this.require(recipeCategory.getRecipes().size() == 9, "Nine equipment recipes required");
            for (Object object : recipeCategory.getRecipes()) {
                this.require(BMSMineralForge.customId(object.getResult()).equals(NS + object.getName()), "Wrong forged result");
                int n2 = object.getIngredients().entrySet().stream().filter(arg_0 -> BMSMineralForge.lambda$selfTest$0((String)itemStackArray2, arg_0)).mapToInt(Map.Entry::getValue).sum();
                this.require(n2 >= 192 && n2 <= 256, "Incorrect bulk block requirement");
                ++n;
            }
        }
        ItemStack itemStack = this.item("mythril_block");
        ItemStack itemStack2 = this.item("mythril_tool_core");
        LinkedHashMap<ItemStack, Integer> linkedHashMap = new LinkedHashMap<ItemStack, Integer>();
        linkedHashMap.put(itemStack, 256);
        linkedHashMap.put(itemStack2, 2);
        itemStackArray2 = new ItemStack[36];
        for (int i = 0; i < 4; ++i) {
            itemStackArray2[i] = itemStack.clone();
            itemStackArray2[i].setAmount(64);
        }
        itemStackArray2[4] = itemStack2.clone();
        itemStackArray2[4].setAmount(2);
        itemStackArray2[5] = new ItemStack(Material.DIAMOND, 9);
        ItemStack[] itemStackArray3 = BMSMineralForge.plan(itemStackArray2, linkedHashMap);
        this.require(itemStackArray3 != null && itemStackArray3[0] == null && itemStackArray3[4] == null && itemStackArray3[5].getAmount() == 9, "Bulk consumption failed");
        this.require(itemStackArray2[0].getAmount() == 64 && itemStackArray2[4].getAmount() == 2, "Planning mutated original inventory");
        itemStackArray2[3].setAmount(63);
        this.require(BMSMineralForge.plan(itemStackArray2, linkedHashMap) == null, "Missing material was accepted");
        itemStackArray2[3] = new ItemStack(Material.PAPER, 64);
        this.require(BMSMineralForge.plan(itemStackArray2, linkedHashMap) == null, "Plain paper bypassed a custom ingredient");
        this.require(!BMSMineralForge.matches(this.item("silver_block"), itemStack), "Different mineral accepted");
        this.require(BMSMineralForge.mineAllowed(0, new ItemStack(Material.DIAMOND_PICKAXE)) && !BMSMineralForge.mineAllowed(1, new ItemStack(Material.DIAMOND_PICKAXE)), "Diamond mining gate failed");
        this.require(BMSMineralForge.mineAllowed(1, new ItemStack(Material.NETHERITE_PICKAXE)) && !BMSMineralForge.mineAllowed(2, new ItemStack(Material.NETHERITE_PICKAXE)), "Netherite mining gate failed");
        this.require(!BMSMineralForge.mineAllowed(2, this.item("mythril_pickaxe")) && BMSMineralForge.mineAllowed(2, this.item("silver_pickaxe")), "Custom pickaxe progression failed");
        for (int i = 0; i < 3; ++i) {
            for (String string : List.of("helmet", "chestplate", "leggings", "boots")) {
                double d = 4.0 + 0.5 * (double)i;
                ItemStack itemStack3 = this.item(TYPES[i] + "_" + string);
                ItemMeta itemMeta = itemStack3.getItemMeta();
                this.require(((Damageable)itemMeta).hasMaxDamage(), "Armor durability missing");
                this.require(itemMeta.getAttributeModifiers(Attribute.ARMOR_TOUGHNESS).stream().anyMatch(attributeModifier -> attributeModifier.getAmount() == d), "Armor toughness progression failed");
            }
        }
        commandSender.sendMessage("BMS Mineral Forge self-test PASS: " + n + " equipment recipes; 7 components; bulk/missing/wrong-item handling; tiered mining; armor progression. Effective armor cap: " + this.armorCap);
    }

    private void repairSelfTest(CommandSender commandSender) {
        this.require(this.ensureReady(), "Forge not ready");
        int n = 0;
        for (String string : List.of("mineral", "crates", "classes", "other")) {
            RecipeCategory recipeCategory = this.manager.getRecipeCategory("bms_repair_" + string);
            this.require(recipeCategory != null, "Missing repair category " + string);
            int n2 = string.equals("classes") ? 6 : (string.equals("other") ? 1 : 2);
            this.require(recipeCategory.getRecipes().size() == n2, "Wrong kit count " + string);
            for (com.forging999.models.Recipe recipe : recipeCategory.getRecipes()) {
                this.require(Objects.equals(BMSMineralForge.customId(recipe.getResult()), "bms_repair:" + recipe.getName().substring(7)), "Repair recipe result is not exact custom item " + recipe.getName());
                this.require(recipe.getResult().getAmount() == 1 && recipe.getIngredients().size() >= 3, "Repair recipe material requirements missing");
                for (Map.Entry entry : recipe.getIngredients().entrySet()) {
                    this.require(!((ItemStack)entry.getKey()).getType().isAir() && (Integer)entry.getValue() > 0, "Invalid repair ingredient");
                }
                this.require(recipe.getTimeInSeconds() == (string.equals("classes") ? 1800 : 900), "Wrong repair forge time");
                ++n;
            }
        }
        this.require(n == 11, "Eleven repair recipes required");
        commandSender.sendMessage("REPAIR FORGE SELF-TEST PASS: 11 exact custom results; four nested groups; positive material costs; correct durations and fuel.");
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (!commandSender.hasPermission("bms.mineralforge.admin")) {
            return true;
        }
        if (stringArray.length > 1 && stringArray[0].equalsIgnoreCase("customitemstest")) {
            Player player = Bukkit.getPlayerExact((String)stringArray[1]);
            if (player != null) {
                this.customItemsUiTest(player);
            }
            return true;
        }
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("keyguardtest")) {
            this.keyGuardTest(commandSender);
            return true;
        }
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("customselftest")) {
            this.customItemsSelfTest(commandSender);
            return true;
        }
        if (stringArray.length > 1 && stringArray[0].equalsIgnoreCase("fueltest")) {
            Player player = Bukkit.getPlayerExact((String)stringArray[1]);
            if (player != null) {
                this.fuelRefillTest(commandSender, player);
            }
            return true;
        }
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("fuelselftest")) {
            this.fuelSelfTest(commandSender);
            return true;
        }
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("repairselftest")) {
            this.repairSelfTest(commandSender);
            return true;
        }
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("selftest")) {
            this.repairSelfTest(commandSender);
            this.selfTest(commandSender);
            this.fertilizerSelfTest(commandSender);
            this.customItemsSelfTest(commandSender);
            this.fuelSelfTest(commandSender);
            return true;
        }
        if (stringArray.length > 1 && stringArray[0].equalsIgnoreCase("fertilizertest")) {
            Player player = Bukkit.getPlayerExact((String)stringArray[1]);
            if (player != null) {
                this.fertilizerUiTest(player);
            }
            return true;
        }
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("reload")) {
            this.reloadConfig();
            this.ready = false;
            this.refresh();
            commandSender.sendMessage("Mineral forge integration reloaded.");
            return true;
        }
        if (stringArray.length > 1 && stringArray[0].equalsIgnoreCase("uitest")) {
            Player player = Bukkit.getPlayerExact((String)stringArray[1]);
            if (player != null) {
                this.uiTest(player);
            }
            return true;
        }
        if (stringArray.length > 1 && stringArray[0].equalsIgnoreCase("open")) {
            Player player = Bukkit.getPlayerExact((String)stringArray[1]);
            if (player != null) {
                this.show(player, "root", "", -1);
            }
            return true;
        }
        commandSender.sendMessage("BMS Mineral Forge ready=" + this.ready + ", effective armor cap=" + this.armorCap);
        for (Player player : Bukkit.getOnlinePlayers()) {
            InventoryHolder inventoryHolder = player.getOpenInventory().getTopInventory().getHolder();
            if (!(inventoryHolder instanceof Menu)) continue;
            Menu menu = (Menu)inventoryHolder;
            commandSender.sendMessage(player.getName() + " is viewing " + menu.kind + " / " + menu.arg);
        }
        return true;
    }

    private static /* synthetic */ boolean lambda$selfTest$0(String string, Map.Entry entry) {
        return Objects.equals(BMSMineralForge.customId((ItemStack)entry.getKey()), NS + string + "_block");
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$fertilizerUiTest$0(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("fertilizers") && var2_3.actions.size() == 17) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "15-item fertilizer menu failed");
        this.testClick(var1_1, 9);
        Bukkit.getScheduler().runTaskLater((Plugin)this, (Runnable)LambdaMetafactory.metafactory(null, null, null, ()V, lambda$fertilizerUiTest$1(org.bukkit.entity.Player ), ()V)((BMSMineralForge)this, (Player)var1_1), 2L);
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$fertilizerUiTest$1(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("confirm")) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Fertilizer confirmation failed");
        this.testClick(var1_1, 32);
        Bukkit.getScheduler().runTaskLater((Plugin)this, (Runnable)LambdaMetafactory.metafactory(null, null, null, ()V, lambda$fertilizerUiTest$2(org.bukkit.entity.Player ), ()V)((BMSMineralForge)this, (Player)var1_1), 2L);
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$fertilizerUiTest$2(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("fertilizers")) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Fertilizer cancel navigation failed");
        this.getLogger().info("FERTILIZER UI TEST PASS: root -> all 15 fertilizers -> confirmation -> cancel. No ingredients or fuel spent.");
    }

    private /* synthetic */ void lambda$keyUiStep$0(Player player, String[][] stringArray, int n) {
        this.keyUiStep(player, stringArray, n + 1);
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$uiTest$0(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("root")) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Forge category interception failed");
        this.testClick(var1_1, 20);
        Bukkit.getScheduler().runTaskLater((Plugin)this, (Runnable)LambdaMetafactory.metafactory(null, null, null, ()V, lambda$uiTest$1(org.bukkit.entity.Player ), ()V)((BMSMineralForge)this, (Player)var1_1), 2L);
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$uiTest$1(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("tiers")) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Tier menu failed");
        this.testClick(var1_1, 20);
        Bukkit.getScheduler().runTaskLater((Plugin)this, (Runnable)LambdaMetafactory.metafactory(null, null, null, ()V, lambda$uiTest$2(org.bukkit.entity.Player ), ()V)((BMSMineralForge)this, (Player)var1_1), 2L);
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$uiTest$2(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("equipment") && var2_3.actions.size() == 11) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Nine-item equipment menu failed");
        this.testClick(var1_1, 10);
        Bukkit.getScheduler().runTaskLater((Plugin)this, (Runnable)LambdaMetafactory.metafactory(null, null, null, ()V, lambda$uiTest$3(org.bukkit.entity.Player ), ()V)((BMSMineralForge)this, (Player)var1_1), 2L);
    }

    /*
     * Unable to fully structure code
     */
    private /* synthetic */ void lambda$uiTest$3(Player var1_1) {
        var3_2 = var1_1.getOpenInventory().getTopInventory().getHolder();
        if (!(var3_2 instanceof Menu)) ** GOTO lbl-1000
        var2_3 = (Menu)var3_2;
        if (var2_3.kind.equals("confirm")) {
            v0 = true;
        } else lbl-1000:
        // 2 sources

        {
            v0 = false;
        }
        this.require(v0, "Forge confirmation failed");
        this.getLogger().info("UI TEST PASS for " + var1_1.getName() + ": native forge -> categories -> Armor & Weapons -> Mythril -> all 9 equipment items -> confirmation. No ingredients or fuel spent.");
        this.show(var1_1, "equipment", "mythril", -1);
    }

    private /* synthetic */ void lambda$clicked$0(Player player, Menu menu, String string) {
        this.execute(player, menu, string);
    }

    static final class Menu
    implements InventoryHolder {
        Inventory inventory;
        final UUID owner;
        final String kind;
        final String arg;
        final int slot;
        final Map<Integer, String> actions = new HashMap<Integer, String>();

        Menu(Player player, String string, String string2, int n) {
            this.owner = player.getUniqueId();
            this.kind = string;
            this.arg = string2;
            this.slot = n;
        }

        public Inventory getInventory() {
            return this.inventory;
        }
    }
}

