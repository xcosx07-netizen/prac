package com.modernpractice;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

public class KitEditorGUI {

    public static final String TITLE_MODES = "§8Kit Editor - Select Mode";
    public static final String TITLE_PREFIX = "§8Edit Kit: ";

    public static void openModeSelector(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, TITLE_MODES);

        ItemStack crystal = new ItemStack(Material.END_CRYSTAL);
        ItemMeta cm = crystal.getItemMeta();
        if (cm != null) {
            cm.setDisplayName("§dCrystal PvP");
            cm.setLore(List.of("§7Click to edit your Crystal kit"));
            crystal.setItemMeta(cm);
        }

        ItemStack mace = new ItemStack(Material.MACE);
        ItemMeta mm = mace.getItemMeta();
        if (mm != null) {
            mm.setDisplayName("§6Mace");
            mm.setLore(List.of("§7Click to edit your Mace kit"));
            mace.setItemMeta(mm);
        }

        inv.setItem(11, crystal);
        inv.setItem(15, mace);
        p.openInventory(inv);
    }

    public static void openEditor(Player p, PracticePlugin plugin, String mode) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE_PREFIX + mode);
        ItemStack[] saved = plugin.getCustomKit(p.getUniqueId(), mode);
        if (saved != null) {
            for (int i = 0; i < Math.min(saved.length, 45); i++) {
                inv.setItem(i, saved[i]);
            }
        } else {
            plugin.populateDefaultKitIntoInventory(inv, mode);
        }

        ItemStack save = new ItemStack(Material.LIME_WOOL);
        ItemMeta sm = save.getItemMeta();
        if (sm != null) {
            sm.setDisplayName("§aSave Kit");
            save.setItemMeta(sm);
        }
        inv.setItem(49, save);
        p.openInventory(inv);
    }
}
