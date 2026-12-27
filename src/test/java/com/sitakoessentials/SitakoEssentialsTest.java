package com.sitakoessentials;

import com.sitakoessentials.command.DonorPerkCommands;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.BackRecord;
import com.sitakoessentials.database.EssentialsDatabase.HomeRecord;
import com.sitakoessentials.database.EssentialsDatabase.MailRecord;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.database.EssentialsDatabase.StoredLocation;
import com.sitakoessentials.database.EssentialsDatabase.VaultRecord;
import com.sitakoessentials.database.EssentialsDatabase.WarpRecord;
import com.sitakoessentials.migration.EssentialsMigrator;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SitakoEssentialsTest {

    @Test
    void testShorthandMoneyParsing() {
        assertEquals(500.0, TextUtil.parseAmount("500"), 0.001);
        assertEquals(10_000.0, TextUtil.parseAmount("10k"), 0.001);
        assertEquals(2_500_000.0, TextUtil.parseAmount("2.5M"), 0.001);
        assertEquals(1_200_000_000.0, TextUtil.parseAmount("$1.2b"), 0.001);
        assertTrue(Double.isNaN(TextUtil.parseAmount("-50")));
        assertTrue(Double.isNaN(TextUtil.parseAmount("abc")));
        assertEquals("$12,345.5", TextUtil.formatMoney(12345.50, "$"));
    }

    @Test
    void testDatabaseEconomyHomesBackHistoryWarpsAndMail(@TempDir Path tempDir) throws Exception {
        File dbFile = tempDir.resolve("sitakoessentials.db").toFile();
        EssentialsDatabase db = new EssentialsDatabase(dbFile, Logger.getLogger("Test"));
        db.init();

        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();

        // 1. Players & Baltop
        db.updateBalance(u1, "Saeed", 150_000.50);
        db.updateBalance(u2, "Ali", 500_000.00);
        var top = db.getTopBalances(10, 0);
        assertEquals(2, top.size());
        assertEquals("Ali", top.get(0).name());
        assertEquals(650_000.50, db.getTotalEconomyBalance(), 0.01);

        // 2. Homes CRUD + icon + rename
        StoredLocation loc = new StoredLocation("world", 10.5, 64.0, -22.5, 90f, 0f);
        db.saveHome(u1, "base", loc, "DIAMOND_BLOCK");
        assertTrue(db.updateHomeIcon(u1, "base", "EMERALD_BLOCK"));
        assertTrue(db.renameHome(u1, "base", "mansion"));
        HomeRecord h = db.getHome(u1, "mansion");
        assertNotNull(h);
        assertEquals("EMERALD_BLOCK", h.iconMaterial());
        assertEquals(10.5, h.loc().x(), 0.001);

        // 3. Back history capped at 5
        for (int i = 1; i <= 7; i++) {
            db.pushBackLocation(u1, i % 2 == 0 ? "DEATH" : "TELEPORT",
                    new StoredLocation("world", i * 10, 64, 0, 0, 0), 5);
        }
        List<BackRecord> hist = db.getBackHistory(u1, 10);
        assertEquals(5, hist.size());
        assertEquals(70.0, hist.get(0).loc().x(), 0.001);

        // 4. Warps & Mail
        db.saveWarp("shops", loc, "saeed1234");
        WarpRecord w = db.getWarp("shops");
        assertNotNull(w);
        assertEquals("shops", w.name());

        db.sendMail(u1, "Ali", "Check my claim!");
        assertEquals(1, db.countUnreadMail(u1));
        List<MailRecord> mails = db.getMail(u1);
        assertEquals(1, mails.size());
        assertEquals("Check my claim!", mails.get(0).message());
        db.markAllMailRead(u1);
        assertEquals(0, db.countUnreadMail(u1));
        db.close();
    }

    @Test
    void testAutomaticEssentialsMigration(@TempDir Path tempDir) throws Exception {
        Path essDir = tempDir.resolve("Essentials");
        Path userdata = essDir.resolve("userdata");
        Path warps = essDir.resolve("warps");
        Files.createDirectories(userdata);
        Files.createDirectories(warps);

        UUID testUuid = UUID.fromString("b0fee5f2-e289-3dc2-8c08-f3cbb7ac8eb3");
        Files.writeString(userdata.resolve(testUuid + ".yml"), """
                teleportenabled: true
                teleportauto: true
                godmode: false
                ip-address: 5.126.73.245
                accepting-pay: true
                money: '1787.40'
                last-account-name: A_Germann
                logoutlocation:
                  world-name: world
                  x: -31050.8
                  y: 73.0
                  z: 24171.1
                  yaw: -153.4
                  pitch: 35.8
                homes:
                  base:
                    world-name: world
                    x: 100.5
                    y: 65.0
                    z: -50.5
                    yaw: 0.0
                    pitch: 0.0
                  farm:
                    world-name: world
                    x: 200.0
                    y: 70.0
                    z: 300.0
                    yaw: 90.0
                    pitch: 10.0
                """, StandardCharsets.UTF_8);

        Files.writeString(warps.resolve("shops.yml"), """
                world-name: Spawn
                x: -70.5
                y: 55.0
                z: 99.2
                yaw: 0.6
                pitch: 3.9
                name: shops
                """, StandardCharsets.UTF_8);

        Files.writeString(essDir.resolve("worth.yml"), """
                worth:
                  diamond: 250.0
                  emerald: 120.5
                """, StandardCharsets.UTF_8);

        EssentialsDatabase db = new EssentialsDatabase(tempDir.resolve("se.db").toFile(), Logger.getLogger("MigrateTest"));
        db.init();

        var res = EssentialsMigrator.migrate(essDir.toFile(), db, Logger.getLogger("MigrateTest"), false);
        assertEquals(1, res.players());
        assertEquals(2, res.homes());
        assertEquals(1, res.warps());
        assertEquals(2, res.worthItems());

        PlayerProfile p = db.loadPlayer(testUuid);
        assertNotNull(p);
        assertEquals("A_Germann", p.name());
        assertEquals(1787.40, p.balance(), 0.001);
        assertTrue(p.tpAuto());
        assertNotNull(p.logoutLocation());
        assertEquals("world", p.logoutLocation().world());

        assertEquals(2, db.listHomes(testUuid).size());
        assertNotNull(db.getWarp("shops"));
        assertEquals(250.0, db.getWorth("DIAMOND"), 0.001);

        // Second run with force=false must be a safe no-op!
        var second = EssentialsMigrator.migrate(essDir.toFile(), db, Logger.getLogger("MigrateTest"), false);
        assertEquals(0, second.players());
        db.close();
    }

    @Test
    void testPlayerVaultsDatabaseAndDonorHelpers(@TempDir Path tempDir) throws Exception {
        EssentialsDatabase db = new EssentialsDatabase(tempDir.resolve("vaults.db").toFile(), Logger.getLogger("VaultTest"));
        db.init();

        UUID owner = UUID.randomUUID();
        byte[] sampleBlob = new byte[]{0x53, 0x56, 0x4C, 0x54, 1, 0, 0, 0, 0};

        // Rename & set icon before storing items, then save contents -> must preserve title & icon!
        db.updateVaultTitle(owner, 1, "Slimefun Gear");
        db.updateVaultIcon(owner, 1, "NETHERITE_CHESTPLATE");
        db.saveVaultContents(owner, 1, sampleBlob, 14);

        VaultRecord loaded = db.loadVault(owner, 1);
        assertNotNull(loaded);
        assertEquals("Slimefun Gear", loaded.customTitle());
        assertEquals("NETHERITE_CHESTPLATE", loaded.iconMaterial());
        assertEquals(14, loaded.itemCount());
        assertArrayEquals(sampleBlob, loaded.contentsBlob());

        db.saveVaultContents(owner, 3, sampleBlob, 5);
        var listed = db.listVaults(owner);
        assertEquals(2, listed.size());
        assertTrue(listed.containsKey(1));
        assertTrue(listed.containsKey(3));
        assertEquals(2, db.countTotalVaults());

        // Reset title cleanly
        db.updateVaultTitle(owner, 1, null);
        assertNull(db.loadVault(owner, 1).customTitle());
        assertEquals(14, db.loadVault(owner, 1).itemCount());

        // Condense rules & compass helpers
        var rules = DonorPerkCommands.getCondenseRules();
        assertEquals(Material.DIAMOND_BLOCK, rules.get(Material.DIAMOND).output());
        assertEquals(9, rules.get(Material.DIAMOND).requiredCount());
        assertEquals(Material.QUARTZ_BLOCK, rules.get(Material.QUARTZ).output());
        assertEquals(4, rules.get(Material.QUARTZ).requiredCount());

        Location origin = new Location(null, 0, 64, 0);
        assertEquals("E", DonorPerkCommands.compassDirection(origin, new Location(null, 10, 64, 0)));
        assertEquals("S", DonorPerkCommands.compassDirection(origin, new Location(null, 0, 64, 10)));
        assertEquals("W", DonorPerkCommands.compassDirection(origin, new Location(null, -10, 64, 0)));
        assertEquals("N", DonorPerkCommands.compassDirection(origin, new Location(null, 0, 64, -10)));
        assertEquals("NE", DonorPerkCommands.compassDirection(origin, new Location(null, 10, 64, -10)));

        db.close();
    }
}
