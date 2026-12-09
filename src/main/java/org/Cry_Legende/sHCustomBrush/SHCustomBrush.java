package org.Cry_Legende.sHCustomBrush;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrushableBlock;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.Permission;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.regex.Pattern;

public class SHCustomBrush extends JavaPlugin implements Listener, TabExecutor {

    private static final String ADMIN = "shcustombrush.admin";
    private static final List<String> SUBCOMMANDS = List.of("add", "remove", "list", "reload");
    /** Position d'un bloc restée dans les données d'un spawner en objet (x:0,y:0,z:0 d'un ancien objet sérialisé). */
    private static final Pattern POSITION = Pattern.compile("(?<=[{,])\\s*[xyz]\\s*:\\s*-?\\d+\\s*(,|(?=}))");

    /** Ce que donne une entrée : un objet du jeu, un objet sérialisé, ou des commandes lancées par la console. */
    private enum Kind { MATERIAL, ITEM, COMMANDS }

    /**
     * Une entrée de la table de loot, lue une fois au chargement. {@code item} est l'objet donné (MATERIAL, ITEM) ou
     * l'icône vue dans le bloc pendant le brossage (COMMANDS).
     */
    private record Loot(Kind kind, ItemStack item, List<String> commands, double chance) {
    }

    /** Commandes des lots trouvés pendant l'événement de drop en cours, lancées s'il n'est pas annulé. */
    private record Pending(BlockDropItemEvent event, Player player, List<String> commands) {
    }

    private File configFile;
    // config.yml tel qu'il a été lu ; null tant qu'il n'a pas pu l'être, pour ne jamais l'écraser avec une table vide
    private YamlConfiguration settings;
    private volatile Map<String, Loot> table = Map.of();
    private final List<String> invalidEntries = new ArrayList<>();
    private Messages messages;
    private NamespacedKey lootKey;
    private final ThreadLocal<Pending> pending = new ThreadLocal<>();
    private ConversionObjets conversion;

    @Override
    public void onEnable() {
        declarePermissions();
        configFile = new File(getDataFolder(), "config.yml");
        lootKey = new NamespacedKey(this, "lot");
        messages = new Messages(this);
        for (String error : reloadAll(true)) {
            getLogger().severe(error.replace('\n', ' '));
        }
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("shcustombrush").setExecutor(this);
        getCommand("shcustombrush").setTabCompleter(this);
        // Spawners donnés autrefois par le pinceau avec une position de bloc dans leurs données : ils ne s'empilaient
        // pas avec les autres spawners du même type
        conversion = new ConversionObjets(this, List.of(Material.SPAWNER), (objet, porteur) -> withoutPosition(objet));
    }

    @Override
    public void onDisable() {
        if (conversion != null) {
            conversion.arreter();
        }
    }

    /** Un premier chargement à chaud n'enregistre pas les permissions de plugin.yml. */
    private void declarePermissions() {
        PluginManager pm = getServer().getPluginManager();
        for (Permission permission : getPluginMeta().getPermissions()) {
            if (pm.getPermission(permission.getName()) == null) {
                pm.addPermission(permission);
            }
        }
    }

    /**
     * Relit config.yml (la table de loot) et messages.yml, en y ajoutant les options nouvelles du jar. Les deux sont
     * d'abord lus à part : si l'un est illisible, rien n'est remplacé (sauf au démarrage, où il n'y a encore rien à
     * conserver).
     *
     * @return une entrée « fichier\nerreur » par fichier illisible, vide si tout a été rechargé
     */
    private List<String> reloadAll(boolean startup) {
        List<String> errors = new ArrayList<>();
        YamlConfiguration newSettings = null;
        YamlConfiguration newMessages = null;
        try {
            // La table de loot est du contenu : les entrées d'exemple du jar ne sont jamais ajoutées au fichier du
            // serveur, ni lues à la place d'une entrée absente
            newSettings = read(this, "config.yml", "LootTable");
            newSettings.setDefaults(new YamlConfiguration());
        } catch (IOException | InvalidConfigurationException e) {
            newSettings = null;
            errors.add(describe("config.yml", e));
        }
        try {
            newMessages = messages.read();
        } catch (IOException | InvalidConfigurationException e) {
            errors.add(describe("messages.yml", e));
        }
        if (!errors.isEmpty() && !startup) {
            return errors;
        }
        if (newSettings != null) {
            settings = newSettings;
            loadTable(newSettings);
        }
        if (newMessages != null) {
            messages.use(newMessages);
        }
        return errors;
    }

    /**
     * Lit un fichier du plugin en y ajoutant les options nouvelles du jar. Une erreur YAML est levée telle que le
     * fichier l'a donnée, sans le nom du fichier que FichierConfig y ajoute.
     */
    static YamlConfiguration read(JavaPlugin plugin, String name, String... contents)
            throws IOException, InvalidConfigurationException {
        try {
            return FichierConfig.charger(plugin, name, contents);
        } catch (InvalidConfigurationException e) {
            if (e.getCause() instanceof InvalidConfigurationException cause) {
                throw cause;
            }
            throw e;
        }
    }

    private static String describe(String file, Exception e) {
        String reason = String.valueOf(e.getMessage()).strip();
        int newline = reason.indexOf('\n');
        return file + "\n" + (newline < 0 ? reason : reason.substring(0, newline));
    }

    private void loadTable(YamlConfiguration yaml) {
        Map<String, Loot> loaded = new LinkedHashMap<>();
        invalidEntries.clear();
        ConfigurationSection section = yaml.getConfigurationSection("LootTable");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                Loot loot = parseLoot(section.getConfigurationSection(name));
                if (loot == null) {
                    getLogger().warning("Entrée de LootTable invalide : " + name);
                    invalidEntries.add(name);
                } else {
                    loaded.put(name, loot);
                }
            }
        }
        table = loaded;
    }

    private static Loot parseLoot(ConfigurationSection entry) {
        if (entry == null) {
            return null;
        }
        double chance = entry.getDouble("chance", 0);
        if (!(chance > 0) || Double.isInfinite(chance)) {
            return null;
        }
        List<String> commands = entry.getStringList("commands").stream()
            .map(String::strip).map(c -> c.startsWith("/") ? c.substring(1) : c).filter(c -> !c.isEmpty()).toList();
        if (!commands.isEmpty()) {
            Material icon = material(entry.getString("icon"));
            return icon == null ? null : new Loot(Kind.COMMANDS, new ItemStack(icon), commands, chance);
        }
        if (entry.contains("material")) {
            Material material = material(entry.getString("material"));
            int amount = entry.getInt("amount", 1);
            if (material == null || amount < 1 || amount > material.getMaxStackSize()) {
                return null;
            }
            return new Loot(Kind.MATERIAL, new ItemStack(material, amount), List.of(), chance);
        }
        String serialized = entry.getString("serializedItem");
        if (serialized == null) {
            return null;
        }
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(serialized);
            ItemStack item = yaml.getItemStack("item");
            return item == null || item.getType().isAir() ? null : new Loot(Kind.ITEM, item, List.of(), chance);
        } catch (InvalidConfigurationException | RuntimeException e) {
            return null;
        }
    }

    /** Objet du jeu qui existe en objet, par son nom (SAND, minecraft:sand, sand). */
    private static Material material(String name) {
        if (name == null) {
            return null;
        }
        Material material = Material.matchMaterial(name.strip());
        return material == null || !material.isItem() || material.isAir() ? null : material;
    }

    // ----------------------------------------------------------------- brossage

    /** Premier coup de pinceau sur un bloc suspect vide : un lot de la table y est caché. */
    @EventHandler
    public void onBrush(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getClickedBlock() == null) {
            return;
        }
        Material blockType = event.getClickedBlock().getType();
        if (blockType != Material.SUSPICIOUS_GRAVEL && blockType != Material.SUSPICIOUS_SAND) {
            return;
        }
        if (event.getPlayer().getInventory().getItemInMainHand().getType() != Material.BRUSH) {
            return;
        }
        if (!(event.getClickedBlock().getState() instanceof BrushableBlock block) || !block.getItem().getType().isAir()) {
            return;
        }
        Map.Entry<String, Loot> drawn = draw();
        if (drawn == null) {
            return;
        }
        block.setItem(hidden(drawn.getKey(), drawn.getValue()));
        block.update(true);
    }

    /**
     * Ce que le bloc garde jusqu'à la fin du brossage : l'objet (ou l'icône) à l'unité, marqué du nom de l'entrée. Le
     * lot lui-même est donné à la fin, d'après la table en vigueur à ce moment.
     */
    private ItemStack hidden(String name, Loot loot) {
        ItemStack shown = loot.item().clone();
        shown.setAmount(1);
        ItemMeta meta = shown.getItemMeta();
        meta.getPersistentDataContainer().set(lootKey, PersistentDataType.STRING, name);
        shown.setItemMeta(meta);
        return shown;
    }

    private Map.Entry<String, Loot> draw() {
        Map<String, Loot> current = table;
        double total = current.values().stream().mapToDouble(Loot::chance).sum();
        if (total <= 0) {
            return null;
        }
        double roll = ThreadLocalRandom.current().nextDouble() * total;
        double accumulated = 0;
        for (Map.Entry<String, Loot> entry : current.entrySet()) {
            accumulated += entry.getValue().chance();
            if (roll < accumulated) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Fin du brossage : l'objet marqué qui sort du bloc devient le lot exact de l'entrée (objet neuf, quantité de la
     * table) ou disparaît au profit de ses commandes. Avant tout autre plugin, pour qu'aucun ne voie l'objet marqué.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(BlockDropItemEvent event) {
        pending.remove();
        BlockState state = event.getBlockState();
        if (state.getType() != Material.SUSPICIOUS_SAND && state.getType() != Material.SUSPICIOUS_GRAVEL) {
            return;
        }
        List<String> commands = new ArrayList<>();
        Iterator<Item> items = event.getItems().iterator();
        while (items.hasNext()) {
            Item item = items.next();
            ItemStack stack = item.getItemStack();
            String name = stack.hasItemMeta()
                ? stack.getItemMeta().getPersistentDataContainer().get(lootKey, PersistentDataType.STRING) : null;
            if (name == null) {
                continue;
            }
            Loot loot = table.get(name);
            if (loot == null) {
                getLogger().warning("Lot « " + name + " » trouvé par " + event.getPlayer().getName()
                    + " absent de LootTable (retiré depuis) : rien n'est donné.");
                items.remove();
            } else if (loot.kind() == Kind.COMMANDS) {
                commands.addAll(loot.commands());
                items.remove();
            } else {
                item.setItemStack(loot.item().clone());
            }
        }
        if (!commands.isEmpty()) {
            pending.set(new Pending(event, event.getPlayer(), commands));
        }
    }

    /** Les commandes ne partent que si le drop a bien eu lieu, au tick suivant sur le fil principal. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDropDone(BlockDropItemEvent event) {
        Pending found = pending.get();
        pending.remove();
        if (found == null || found.event() != event || event.isCancelled()) {
            return;
        }
        String player = found.player().getName();
        List<String> commands = found.commands().stream().map(c -> c.replace("%player%", player)).toList();
        getServer().getScheduler().runTask(this, () -> {
            for (String command : commands) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            }
        });
    }

    @EventHandler
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (event.getEntityType() == EntityType.FALLING_BLOCK) {
            Material type = event.getBlock().getType();
            if (type == Material.SUSPICIOUS_GRAVEL || type == Material.SUSPICIOUS_SAND) {
                event.setCancelled(true);
            }
        }
    }

    /**
     * Spawner dont les données gardent une position de bloc : même spawner sans elle, ou null s'il n'en a pas. Une
     * position n'a pas de sens dans un objet et l'empêche de s'empiler avec les autres spawners du même type.
     */
    private static ItemStack withoutPosition(ItemStack item) {
        if (!item.hasItemMeta()) {
            return null;
        }
        String components = item.getItemMeta().getAsComponentString();
        int start = components.indexOf("block_entity_data=");
        if (start < 0) {
            return null;
        }
        int end = closingBrace(components, components.indexOf('{', start));
        if (end < 0) {
            return null;
        }
        String data = components.substring(start, end + 1);
        String cleaned = POSITION.matcher(data).replaceAll("").replace(",}", "}");
        if (cleaned.equals(data)) {
            return null;
        }
        ItemStack fixed = Bukkit.getItemFactory().createItemStack(
            item.getType().getKey() + components.substring(0, start) + cleaned + components.substring(end + 1));
        return fixed.getType() == item.getType() ? fixed : null;
    }

    /** Index de l'accolade qui ferme celle de {@code open} (chaînes entre guillemets sautées), -1 si aucune. */
    private static int closingBrace(String text, int open) {
        if (open < 0) {
            return -1;
        }
        int depth = 0;
        char quote = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    // ----------------------------------------------------------------- commande

    private static boolean can(CommandSender sender, String sub) {
        return sender.hasPermission(ADMIN + "." + sub) || sender.hasPermission(ADMIN);
    }

    private static List<String> allowed(CommandSender sender) {
        return SUBCOMMANDS.stream().filter(sub -> can(sender, sub)).toList();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        List<String> allowed = allowed(sender);
        if (allowed.isEmpty()) {
            messages.send(sender, "no-permission");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!allowed.contains(sub)) {
            if (SUBCOMMANDS.contains(sub)) {
                messages.send(sender, "no-permission");
            } else {
                messages.send(sender, "usage", "%subcommands%", String.join("|", allowed));
            }
            return true;
        }
        switch (sub) {
            case "add" -> add(sender, args);
            case "remove" -> remove(sender, args);
            case "list" -> list(sender);
            default -> reload(sender);
        }
        return true;
    }

    private void add(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "player-only");
            return;
        }
        if (args.length != 3) {
            messages.send(sender, "usage-add");
            return;
        }
        ItemStack itemInHand = player.getInventory().getItemInMainHand();
        if (itemInHand.getType() == Material.AIR) {
            messages.send(sender, "hold-item");
            return;
        }
        double chance;
        try {
            chance = Double.parseDouble(args[2]);
        } catch (NumberFormatException e) {
            chance = -1;
        }
        if (!(chance > 0) || Double.isInfinite(chance)) {
            messages.send(sender, "invalid-chance");
            return;
        }
        if (settings == null) {
            messages.send(sender, "config-unreadable");
            return;
        }
        String path = "LootTable." + args[1];
        settings.set(path, null);
        if (itemInHand.isSimilar(new ItemStack(itemInHand.getType()))) {
            // Objet du jeu sans aucune donnée : écrit par son nom, il reste identique à tous les autres
            settings.set(path + ".material", itemInHand.getType().name());
            settings.set(path + ".amount", itemInHand.getAmount());
        } else {
            YamlConfiguration serializer = new YamlConfiguration();
            serializer.set("item", itemInHand.clone());
            settings.set(path + ".serializedItem", serializer.saveToString());
        }
        settings.set(path + ".chance", chance);
        if (!save()) {
            messages.send(sender, "save-failed");
            return;
        }
        loadTable(settings);
        messages.send(sender, "loot-added", "%name%", args[1], "%chance%", String.valueOf(chance));
    }

    private void remove(CommandSender sender, String[] args) {
        if (args.length != 2) {
            messages.send(sender, "usage-remove");
            return;
        }
        if (settings == null) {
            messages.send(sender, "config-unreadable");
            return;
        }
        if (!settings.isConfigurationSection("LootTable." + args[1])) {
            messages.send(sender, "loot-not-found", "%name%", args[1]);
            return;
        }
        settings.set("LootTable." + args[1], null);
        if (!save()) {
            messages.send(sender, "save-failed");
            return;
        }
        loadTable(settings);
        messages.send(sender, "loot-removed", "%name%", args[1]);
    }

    private void list(CommandSender sender) {
        Map<String, Loot> current = table;
        if (current.isEmpty() && invalidEntries.isEmpty()) {
            messages.send(sender, "list-empty");
            return;
        }
        double total = current.values().stream().mapToDouble(Loot::chance).sum();
        messages.send(sender, "list-header", "%count%", String.valueOf(current.size()), "%total%", format(total));
        for (Map.Entry<String, Loot> entry : current.entrySet()) {
            Loot loot = entry.getValue();
            String percent = format(loot.chance() * 100 / total);
            if (loot.kind() == Kind.COMMANDS) {
                messages.send(sender, "list-entry-commands", "%name%", entry.getKey(), "%chance%", format(loot.chance()),
                    "%percent%", percent, "%commands%", String.join(" ; ", loot.commands()));
            } else {
                messages.send(sender, "list-entry", "%name%", entry.getKey(), "%chance%", format(loot.chance()),
                    "%percent%", percent, "%item%", loot.item().getType().name().toLowerCase(Locale.ROOT),
                    "%amount%", String.valueOf(loot.item().getAmount()));
            }
        }
        if (!invalidEntries.isEmpty()) {
            messages.send(sender, "list-invalid", "%names%", String.join(", ", invalidEntries));
        }
    }

    private void reload(CommandSender sender) {
        List<String> errors = reloadAll(false);
        if (!errors.isEmpty()) {
            for (String error : errors) {
                int split = error.indexOf('\n');
                messages.send(sender, "reload-error", "%file%", error.substring(0, split), "%error%", error.substring(split + 1));
            }
            return;
        }
        messages.send(sender, "reload-ok", "%count%", String.valueOf(table.size()));
        if (!invalidEntries.isEmpty()) {
            messages.send(sender, "reload-invalid", "%names%", String.join(", ", invalidEntries));
        }
    }

    private boolean save() {
        try {
            settings.save(configFile);
            return true;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Écriture de config.yml impossible", e);
            return false;
        }
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        List<String> allowed = allowed(sender);
        List<String> suggestions = new ArrayList<>();
        if (args.length == 1) {
            suggestions.addAll(allowed);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("remove") && allowed.contains("remove")) {
            suggestions.addAll(table.keySet());
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return suggestions.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
