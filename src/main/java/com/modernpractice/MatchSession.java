package com.modernpractice;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

public class MatchSession {

    public enum MatchType {
        DUEL_1V1,
        PARTY_SPLIT,
        PARTY_FFA,
        PARTY_VS_PARTY
    }

    private final PracticePlugin plugin;
    private final String mode;
    private final MatchType matchType;
    private final List<UUID> teamA;
    private final List<UUID> teamB;
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> spectators = new HashSet<>();
    private final String arenaKey;
    private boolean ended = false;

    public MatchSession(PracticePlugin plugin, String mode, MatchType matchType,
                        List<UUID> teamA, List<UUID> teamB, String arenaKey) {
        this.plugin = plugin;
        this.mode = mode;
        this.matchType = matchType;
        this.teamA = new ArrayList<>(teamA);
        this.teamB = new ArrayList<>(teamB);
        this.arenaKey = arenaKey;
        this.alive.addAll(teamA);
        this.alive.addAll(teamB);
    }

    public String getMode() {
        return mode;
    }

    public String getArenaKey() {
        return arenaKey;
    }

    public Set<UUID> getAlive() {
        return Collections.unmodifiableSet(alive);
    }

    public boolean isParticipant(UUID id) {
        return teamA.contains(id) || teamB.contains(id);
    }

    public void start() {
        Location p1 = plugin.getLocation(mode + ".p1");
        Location p2 = plugin.getLocation(mode + ".p2");

        for (UUID id : teamA) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.registerMatch(id, this);
                p.setGameMode(GameMode.SURVIVAL);
                if (p1 != null) p.teleport(p1);
                plugin.applyKit(p, mode);
            }
        }
        for (UUID id : teamB) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.registerMatch(id, this);
                p.setGameMode(GameMode.SURVIVAL);
                if (p2 != null) p.teleport(p2);
                plugin.applyKit(p, mode);
            }
        }
    }

    public void onPlayerEliminated(Player victim, boolean disconnected) {
        if (ended) return;
        UUID vid = victim.getUniqueId();
        alive.remove(vid);

        if (!disconnected && victim.isOnline()) {
            enterSpectator(victim);
        }

        if (matchType == MatchType.PARTY_FFA) {
            if (alive.size() <= 1) {
                UUID winnerId = alive.stream().findFirst().orElse(null);
                finishMatch(winnerId == null ? Collections.emptyList() : List.of(winnerId),
                        allParticipantsExcept(winnerId));
            }
            return;
        }

        boolean teamAAlive = teamA.stream().anyMatch(alive::contains);
        boolean teamBAlive = teamB.stream().anyMatch(alive::contains);

        if (!teamAAlive || !teamBAlive) {
            List<UUID> winners = teamAAlive ? teamA : teamB;
            List<UUID> losers = teamAAlive ? teamB : teamA;
            finishMatch(winners, losers);
        }
    }

    private List<UUID> allParticipantsExcept(UUID winnerId) {
        List<UUID> list = new ArrayList<>();
        for (UUID id : teamA) if (!id.equals(winnerId)) list.add(id);
        for (UUID id : teamB) if (!id.equals(winnerId)) list.add(id);
        return list;
    }

    public void enterSpectator(Player p) {
        spectators.add(p.getUniqueId());
        p.getInventory().clear();
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlight(true);
        p.setFlying(true);

        ItemStack compass = new ItemStack(Material.COMPASS);
        ItemMeta cm = compass.getItemMeta();
        if (cm != null) {
            cm.setDisplayName("§bSpectator Compass");
            compass.setItemMeta(cm);
        }
        p.getInventory().setItem(0, compass);

        ItemStack limeDye = new ItemStack(Material.LIME_DYE);
        ItemMeta lm = limeDye.getItemMeta();
        if (lm != null) {
            lm.setDisplayName("§aShow / Hide Players");
            limeDye.setItemMeta(lm);
        }
        p.getInventory().setItem(4, limeDye);

        ItemStack redDye = new ItemStack(Material.RED_DYE);
        ItemMeta rm = redDye.getItemMeta();
        if (rm != null) {
            rm.setDisplayName("§cLeave Spectator");
            redDye.setItemMeta(rm);
        }
        p.getInventory().setItem(8, redDye);
    }

    public void exitSpectatorToLobby(Player p) {
        spectators.remove(p.getUniqueId());
        plugin.unregisterMatch(p.getUniqueId());
        p.setFlying(false);
        p.setAllowFlight(false);
        plugin.sendToLobby(p);
    }

    private void finishMatch(List<UUID> winners, List<UUID> losers) {
        if (ended) return;
        ended = true;

        Set<UUID> matchPlayers = new LinkedHashSet<>();
        matchPlayers.addAll(teamA);
        matchPlayers.addAll(teamB);

        for (UUID id : winners) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendTitle("§a§lYOU WIN", "§7+25 XP", 10, 40, 10);
                plugin.rewardWin(p);
            }
        }
        for (UUID id : losers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendTitle("§c§lYOU LOST", "§7Good game", 10, 40, 10);
                plugin.recordLoss(p);
            }
        }

        String summary = "§bPractice » §aWinners: §f" + namesOf(winners) + " §7| §cLosers: §f" + namesOf(losers);
        for (UUID id : matchPlayers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(summary);
        }

        new BukkitRunnable() {
            @Override
            public void run() {
                for (UUID id : matchPlayers) {
                    plugin.unregisterMatch(id);
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && p.isOnline()) {
                        p.setFlying(false);
                        p.setAllowFlight(false);
                        plugin.sendToLobby(p);
                    }
                }
                plugin.releaseArena(arenaKey);
            }
        }.runTaskLater(plugin, 40L);
    }

    private String namesOf(List<UUID> ids) {
        if (ids.isEmpty()) return "None";
        List<String> names = new ArrayList<>();
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            names.add(p != null ? p.getName() : id.toString().substring(0, 6));
        }
        return String.join(", ", names);
    }
}
