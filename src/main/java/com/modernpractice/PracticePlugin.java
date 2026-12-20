package com.modernpractice;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class PracticePlugin extends JavaPlugin implements Listener {

    private File spawnsFile;
    private FileConfiguration spawnsConfig;

    private final Map<UUID, MatchSession> activeMatches = new HashMap<>();
    private final Set<String> busyArenas = new HashSet<>();

    private final Map<UUID, UUID> partyMembers = new HashMap<>();
    private final Map<UUID, Set<UUID>> partyInvites = new HashMap<>();
    private final Set<UUID> publicParties = new HashSet<>();
    private final Set<UUID> privateParties = new HashSet<>();

    private final Map<UUID, UUID> pendingDuelTarget = new HashMap<>();
    private final Map<UUID, String> pendingDuelMode = new HashMap<>();
    private final Map<UUID, UUID> incomingDuelFrom = new HashMap<>();

    private final Map<UUID, MatchSession.MatchType> pendingPartyMatchType = new HashMap<>();
    private final Set<UUID> hiddenInSpectator = new HashSet<>();
    private final Map<String, ItemStack[]> customKits = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSpawns();
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    private void loadSpawns() {
        spawnsFile = new File(getDataFolder(), "spawns.yml");
        if (!spawnsFile.exists()) {
            spawnsFile.getParentFile().mkdirs();
            try {
                spawnsFile.createNewFile();
            } catch (IOException ignored) {
            }
        }
        spawnsConfig = YamlConfiguration.loadConfiguration(spawnsFile);
    }

    public void setLocation(String key, Location loc) {
        spawnsConfig.set(key + ".world", loc.getWorld().getName());
        spawnsConfig.set(key + ".x", loc.getX());
        spawnsConfig.set(key + ".y", loc.getY());
        spawnsConfig.set(key + ".z", loc.getZ());
        spawnsConfig.set(key + ".yaw", loc.getYaw());
        spawnsConfig.set(key + ".pitch", loc.getPitch());
        try {
            spawnsConfig.save(spawnsFile);
        } catch (IOException ignored) {
        }
    }

    public Location getLocation(String key) {
        String worldName = spawnsConfig.getString(key + ".world");
        if (worldName == null) return null;
        World w = Bukkit.getWorld(worldName);
        if (w == null) return null;
        return new Location(
                w,
                spawnsConfig.getDouble(key + ".x"),
                spawnsConfig.getDouble(key + ".y"),
                spawnsConfig.getDouble(key + ".z"),
                (float) spawnsConfig.getDouble(key + ".yaw"),
                (float) spawnsConfig.getDouble(key + ".pitch")
        );
    }

    public void registerMatch(UUID id, MatchSession session) {
        activeMatches.put(id, session);
    }

    public void unregisterMatch(UUID id) {
        activeMatches.remove(id);
    }

    public void releaseArena(String arenaKey) {
        busyArenas.remove(arenaKey);
    }

    public void rewardWin(Player p) {
        p.giveExp(25);
    }

    public void recordLoss(Player p) {
    }

    public void sendToLobby(Player p) {
        Location lobby = getLocation("lobby");
        if (lobby != null) {
            p.teleport(lobby);
        }
        p.setGameMode(GameMode.ADVENTURE);
        giveLobbyHotbar(p);
    }

    public void giveLobbyHotbar(Player p) {
        p.getInventory().clear();

        p.getInventory().setItem(0, named(Material.DIAMOND_SWORD, "§bPlay / Queue"));
        p.getInventory().setItem(1, named(Material.REDSTONE_TORCH, "§cDuel Player"));
        p.getInventory().setItem(4, named(Material.IRON_AXE, "§eParty Modes"));
        p.getInventory().setItem(7, named(Material.ANVIL, "§6Party Settings"));
        p.getInventory().setItem(8, named(Material.BOOK, "§aKit Editor"));
    }

    private ItemStack named(Material mat, String name) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            item.setItemMeta(meta);
        }
        return item;
    }

    public ItemStack[] getCustomKit(UUID id, String mode) {
        return customKits.get(id + ":" + mode);
    }

    public void populateDefaultKitIntoInventory(Inventory inv, String mode) {
        if ("MACE".equalsIgnoreCase(mode)) {
            inv.setItem(0, new ItemStack(Material.MACE));
            inv.setItem(1, new ItemStack(Material.WIND_CHARGE, 32));
            inv.setItem(2, new ItemStack(Material.ELYTRA));
        } else {
            inv.setItem(0, new ItemStack(Material.NETHERITE_SWORD));
            inv.setItem(1, new ItemStack(Material.END_CRYSTAL, 64));
            inv.setItem(2, new ItemStack(Material.OBSIDIAN, 64));
            inv.setItem(3, new ItemStack(Material.RESPAWN_ANCHOR, 64));
            inv.setItem(4, new ItemStack(Material.GLOWSTONE, 64));
        }
    }

    public void applyKit(Player p, String mode) {
        p.getInventory().clear();
        ItemStack[] saved = getCustomKit(p.getUniqueId(), mode);
        if (saved != null) {
            for (int i = 0; i < Math.min(saved.length, 36); i++) {
                p.getInventory().setItem(i, saved[i]);
            }
        } else {
            Inventory temp = Bukkit.createInventory(null, 36);
            populateDefaultKitIntoInventory(temp, mode);
            p.getInventory().setContents(temp.getContents());
        }
    }

    private UUID getLeader(UUID p) {
        return partyMembers.getOrDefault(p, p);
    }

    private List<UUID> getPartyRoster(UUID leader) {
        List<UUID> list = new ArrayList<>();
        list.add(leader);
        for (Map.Entry<UUID, UUID> e : partyMembers.entrySet()) {
            if (e.getValue().equals(leader)) list.add(e.getKey());
        }
        return list;
    }

    private boolean startMatchIfArenaFree(String mode, MatchSession.MatchType type, List<UUID> teamA, List<UUID> teamB) {
        String arenaKey = mode.toLowerCase(Locale.ROOT);
        if (busyArenas.contains(arenaKey)) {
            for (UUID id : teamA) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.sendMessage("§cArena is currently busy, try again in a moment.");
            }
            return false;
        }
        busyArenas.add(arenaKey);
        MatchSession session = new MatchSession(this, mode, type, teamA, teamB, arenaKey);
        session.start();
        return true;
    }

    private void openModeMenu(Player p, String title) {
        Inventory inv = Bukkit.createInventory(null, 27, title);
        inv.setItem(11, named(Material.END_CRYSTAL, "§dCrystal PvP"));
        inv.setItem(15, named(Material.MACE, "§6Mace"));
        p.openInventory(inv);
    }

    private void openTorchHeadsMenu(Player p) {
        List<Player> candidates = new ArrayList<>();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(p.getUniqueId())) continue;
            if (activeMatches.containsKey(other.getUniqueId())) continue;
            candidates.add(other);
        }
        Inventory inv = Bukkit.createInventory(null, 54, "§8Select Player to Duel");
        int slot = 0;
        for (Player other : candidates) {
            if (slot >= 54) break;
            ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) skull.getItemMeta();
            if (meta != null) {
                meta.setOwningPlayer(other);
                meta.setDisplayName("§e" + other.getName());
                skull.setItemMeta(meta);
            }
            inv.setItem(slot++, skull);
        }
        p.openInventory(inv);
    }

    private void openSpectatorCompassMenu(Player p, MatchSession session) {
        Inventory inv = Bukkit.createInventory(null, 54, "§8Spectate Alive Players");
        int slot = 0;
        for (UUID aliveId : session.getAlive()) {
            Player target = Bukkit.getPlayer(aliveId);
            if (target == null || slot >= 54) continue;
            ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) skull.getItemMeta();
            if (meta != null) {
                meta.setOwningPlayer(target);
                meta.setDisplayName("§a" + target.getName());
                skull.setItemMeta(meta);
            }
            inv.setItem(slot++, skull);
        }
        p.openInventory(inv);
    }

    private void openPartyAnvilMenu(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, "§8Party Settings");
        UUID leader = getLeader(p.getUniqueId());
        boolean isPublic = publicParties.contains(leader);

        inv.setItem(11, named(isPublic ? Material.LIME_WOOL : Material.RED_WOOL,
                isPublic ? "§aPublic Party (/p join)" : "§cPrivate Party (/p privacy)"));
        inv.setItem(15, named(Material.DIAMOND_SWORD, "§eDuel Requests Info"));
        p.openInventory(inv);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sendToLobby(e.getPlayer());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (activeMatches.containsKey(p.getUniqueId())) return;
        Location lobby = getLocation("lobby");
        if (lobby != null && lobby.getWorld() != null && p.getWorld().equals(lobby.getWorld())) {
            giveLobbyHotbar(p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        MatchSession session = activeMatches.remove(p.getUniqueId());
        if (session != null) {
            session.onPlayerEliminated(p, true);
        }
        partyMembers.remove(p.getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        MatchSession session = activeMatches.get(p.getUniqueId());
        if (session == null) return;

        e.getDrops().clear();
        e.setDroppedExp(0);

        Bukkit.getScheduler().runTask(this, () -> {
            p.spigot().respawn();
            session.onPlayerEliminated(p, false);
        });
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack item = e.getItem();
        if (item == null || !item.hasItemMeta()) return;

        MatchSession session = activeMatches.get(p.getUniqueId());
        if (session != null) {
            if (item.getType() == Material.COMPASS) {
                e.setCancelled(true);
                openSpectatorCompassMenu(p, session);
            } else if (item.getType() == Material.LIME_DYE || item.getType() == Material.GRAY_DYE) {
                e.setCancelled(true);
                boolean hide = !hiddenInSpectator.contains(p.getUniqueId());
                if (hide) {
                    hiddenInSpectator.add(p.getUniqueId());
                    for (Player other : Bukkit.getOnlinePlayers()) p.hidePlayer(this, other);
                    p.getInventory().setItem(4, named(Material.GRAY_DYE, "§7Players Hidden"));
                } else {
                    hiddenInSpectator.remove(p.getUniqueId());
                    for (Player other : Bukkit.getOnlinePlayers()) p.showPlayer(this, other);
                    p.getInventory().setItem(4, named(Material.LIME_DYE, "§aShow / Hide Players"));
                }
            } else if (item.getType() == Material.RED_DYE) {
                e.setCancelled(true);
                session.exitSpectatorToLobby(p);
            }
            return;
        }

        switch (item.getType()) {
            case DIAMOND_SWORD -> {
                e.setCancelled(true);
                openModeMenu(p, "§8Queue - Select Mode");
            }
            case REDSTONE_TORCH -> {
                e.setCancelled(true);
                openTorchHeadsMenu(p);
            }
            case IRON_AXE -> {
                e.setCancelled(true);
                Inventory inv = Bukkit.createInventory(null, 27, "§8Party Modes");
                inv.setItem(11, named(Material.ORANGE_WOOL, "§6Party Split"));
                inv.setItem(13, named(Material.RED_WOOL, "§cParty FFA"));
                inv.setItem(15, named(Material.DIAMOND_SWORD, "§bParty Duel"));
                p.openInventory(inv);
            }
            case ANVIL -> {
                e.setCancelled(true);
                openPartyAnvilMenu(p);
            }
            case BOOK -> {
                e.setCancelled(true);
                KitEditorGUI.openModeSelector(p);
            }
            default -> {
            }
        }
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof Player target)) return;
        Player p = e.getPlayer();
        ItemStack item = p.getInventory().getItemInMainHand();
        if (item.getType() == Material.REDSTONE_TORCH) {
            e.setCancelled(true);
            if (activeMatches.containsKey(target.getUniqueId())) {
                p.sendMessage("§cThat player is currently in a match.");
                return;
            }
            pendingDuelTarget.put(p.getUniqueId(), target.getUniqueId());
            openModeMenu(p, "§8Duel Mode - " + target.getName());
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String title = e.getView().getTitle();
        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;

        if (title.equals(KitEditorGUI.TITLE_MODES)) {
            e.setCancelled(true);
            if (clicked.getType() == Material.END_CRYSTAL) KitEditorGUI.openEditor(p, this, "CRYSTAL");
            if (clicked.getType() == Material.MACE) KitEditorGUI.openEditor(p, this, "MACE");
            return;
        }

        if (title.startsWith(KitEditorGUI.TITLE_PREFIX)) {
            String mode = title.replace(KitEditorGUI.TITLE_PREFIX, "");
            if (e.getRawSlot() == 49) {
                e.setCancelled(true);
                ItemStack[] kit = new ItemStack[45];
                for (int i = 0; i < 45; i++) kit[i] = e.getInventory().getItem(i);
                customKits.put(p.getUniqueId() + ":" + mode, kit);
                p.closeInventory();
                p.sendMessage("§aSaved " + mode + " kit.");
            }
            return;
        }

        if (title.equals("§8Spectate Alive Players")) {
            e.setCancelled(true);
            if (clicked.getType() == Material.PLAYER_HEAD && clicked.getItemMeta() instanceof SkullMeta meta && meta.getOwningPlayer() != null) {
                Player target = Bukkit.getPlayer(meta.getOwningPlayer().getUniqueId());
                if (target != null) p.teleport(target.getLocation());
                p.closeInventory();
            }
            return;
        }

        if (title.equals("§8Select Player to Duel")) {
            e.setCancelled(true);
            if (clicked.getType() == Material.PLAYER_HEAD && clicked.getItemMeta() instanceof SkullMeta meta && meta.getOwningPlayer() != null) {
                pendingDuelTarget.put(p.getUniqueId(), meta.getOwningPlayer().getUniqueId());
                openModeMenu(p, "§8Duel Mode");
            }
            return;
        }

        if (title.equals("§8Party Modes")) {
            e.setCancelled(true);
            if (clicked.getType() == Material.ORANGE_WOOL) {
                pendingPartyMatchType.put(p.getUniqueId(), MatchSession.MatchType.PARTY_SPLIT);
                openModeMenu(p, "§8Party Split - Mode");
            } else if (clicked.getType() == Material.RED_WOOL) {
                pendingPartyMatchType.put(p.getUniqueId(), MatchSession.MatchType.PARTY_FFA);
                openModeMenu(p, "§8Party FFA - Mode");
            } else if (clicked.getType() == Material.DIAMOND_SWORD) {
                pendingPartyMatchType.put(p.getUniqueId(), MatchSession.MatchType.PARTY_VS_PARTY);
                openTorchHeadsMenu(p);
            }
            return;
        }

        if (title.equals("§8Party Settings")) {
            e.setCancelled(true);
            UUID leader = getLeader(p.getUniqueId());
            if (clicked.getType() == Material.LIME_WOOL || clicked.getType() == Material.RED_WOOL) {
                if (publicParties.contains(leader)) {
                    publicParties.remove(leader);
                    privateParties.add(leader);
                    p.sendMessage("§cParty set to PRIVATE.");
                } else {
                    privateParties.remove(leader);
                    publicParties.add(leader);
                    p.sendMessage("§aParty set to PUBLIC.");
                }
                openPartyAnvilMenu(p);
            }
            return;
        }

        if (title.startsWith("§8Duel Mode")) {
            e.setCancelled(true);
            String mode = clicked.getType() == Material.MACE ? "MACE" : "CRYSTAL";
            UUID targetId = pendingDuelTarget.remove(p.getUniqueId());
            if (targetId == null) return;
            Player target = Bukkit.getPlayer(targetId);
            if (target == null || activeMatches.containsKey(targetId)) {
                p.sendMessage("§cTarget is unavailable or in a match.");
                p.closeInventory();
                return;
            }
            pendingDuelMode.put(p.getUniqueId(), mode);
            incomingDuelFrom.put(targetId, p.getUniqueId());
            p.sendMessage("§aDuel sent to " + target.getName() + " (" + mode + ").");
            target.sendMessage("§e" + p.getName() + " challenged you to " + mode + ". Use /duel " + p.getName());
            p.closeInventory();
            return;
        }

        if (title.startsWith("§8Party Split") || title.startsWith("§8Party FFA")) {
            e.setCancelled(true);
            String mode = clicked.getType() == Material.MACE ? "MACE" : "CRYSTAL";
            MatchSession.MatchType type = pendingPartyMatchType.getOrDefault(p.getUniqueId(), MatchSession.MatchType.PARTY_FFA);
            List<UUID> roster = getPartyRoster(getLeader(p.getUniqueId()));
            List<UUID> a = new ArrayList<>();
            List<UUID> b = new ArrayList<>();
            for (int i = 0; i < roster.size(); i++) {
                if (type == MatchSession.MatchType.PARTY_SPLIT && i % 2 == 1) b.add(roster.get(i));
                else a.add(roster.get(i));
            }
            startMatchIfArenaFree(mode, type, a, b);
            p.closeInventory();
            return;
        }

        if (title.equals("§8Queue - Select Mode")) {
            e.setCancelled(true);
            String mode = clicked.getType() == Material.MACE ? "MACE" : "CRYSTAL";
            p.sendMessage("§aQueued for " + mode + ".");
            p.closeInventory();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;

        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "prac" -> {
                if (args.length == 1 && args[0].equalsIgnoreCase("setlobby")) {
                    setLocation("lobby", p.getLocation());
                    p.sendMessage("§aLobby spawn saved.");
                    return true;
                }
                if (args.length == 3 && args[0].equalsIgnoreCase("setspawn")) {
                    setLocation(args[1].toLowerCase(Locale.ROOT) + ".p" + args[2], p.getLocation());
                    p.sendMessage("§aSpawn saved.");
                    return true;
                }
            }
            case "party" -> {
                if (args.length == 2 && args[0].equalsIgnoreCase("invite")) {
                    if (activeMatches.containsKey(p.getUniqueId())) {
                        p.sendMessage("§cYou cannot invite while in a match.");
                        return true;
                    }
                    Player target = Bukkit.getPlayer(args[1]);
                    if (target == null) return true;
                    partyInvites.computeIfAbsent(target.getUniqueId(), k -> new HashSet<>()).add(p.getUniqueId());
                    p.sendMessage("§aInvited " + target.getName());
                    target.sendMessage("§eParty invite from " + p.getName() + " (/party accept " + p.getName() + ")");
                    return true;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("accept")) {
                    Player leader = Bukkit.getPlayer(args[1]);
                    if (leader == null) return true;
                    Set<UUID> invs = partyInvites.get(p.getUniqueId());
                    if (invs != null && invs.remove(leader.getUniqueId())) {
                        partyMembers.put(p.getUniqueId(), leader.getUniqueId());
                        p.sendMessage("§aJoined party.");
                    }
                    return true;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("join")) {
                    Player leader = Bukkit.getPlayer(args[1]);
                    if (leader == null) return true;
                    if (!publicParties.contains(leader.getUniqueId()) || privateParties.contains(leader.getUniqueId())) {
                        p.sendMessage("§cThat party is private.");
                        return true;
                    }
                    partyMembers.put(p.getUniqueId(), leader.getUniqueId());
                    p.sendMessage("§aJoined public party.");
                    return true;
                }
                if (args.length == 1 && args[0].equalsIgnoreCase("privacy")) {
                    UUID leader = getLeader(p.getUniqueId());
                    if (privateParties.remove(leader)) {
                        publicParties.add(leader);
                        p.sendMessage("§aParty is now PUBLIC.");
                    } else {
                        privateParties.add(leader);
                        publicParties.remove(leader);
                        p.sendMessage("§cParty is now PRIVATE.");
                    }
                    return true;
                }
                if (args.length == 1 && args[0].equalsIgnoreCase("leave")) {
                    partyMembers.remove(p.getUniqueId());
                    p.sendMessage("§eLeft party.");
                    return true;
                }
            }
            case "duel" -> {
                if (args.length == 1) {
                    Player challenger = Bukkit.getPlayer(args[0]);
                    if (challenger != null && challenger.getUniqueId().equals(incomingDuelFrom.get(p.getUniqueId()))) {
                        incomingDuelFrom.remove(p.getUniqueId());
                        String mode = pendingDuelMode.getOrDefault(challenger.getUniqueId(), "CRYSTAL");
                        startMatchIfArenaFree(mode, MatchSession.MatchType.DUEL_1V1,
                                List.of(challenger.getUniqueId()), List.of(p.getUniqueId()));
                    }
                    return true;
                }
            }
            case "leave" -> {
                MatchSession session = activeMatches.get(p.getUniqueId());
                if (session != null) {
                    session.exitSpectatorToLobby(p);
                } else {
                    sendToLobby(p);
                }
                return true;
            }
        }
        return true;
    }
}
