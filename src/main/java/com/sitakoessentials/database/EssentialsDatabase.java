package com.sitakoessentials.database;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite WAL persistence for SitakoEssentials:
 * - players (balances, nicknames, toggles, flight state/trail, last/logout locations, seen/IP)
 * - homes (named homes with custom GUI icon materials)
 * - back_history (up to 5 recent Death & Teleport locations per player)
 * - warps (server warps)
 * - mail (offline player inbox)
 * - worth (item worth table)
 * - meta (migration flags)
 */
public final class EssentialsDatabase {

    public record StoredLocation(String world, double x, double y, double z, float yaw, float pitch) {}

    public record PlayerProfile(
            UUID uuid,
            String name,
            double balance,
            String nickname,
            boolean tpToggle,
            boolean tpAuto,
            boolean payToggle,
            boolean payConfirm,
            boolean msgToggle,
            boolean socialSpy,
            boolean godMode,
            boolean flyEnabled,
            String flyTrail,
            StoredLocation logoutLocation,
            long lastLogin,
            long lastLogout,
            String lastIp
    ) {}

    public record HomeRecord(String name, StoredLocation loc, String iconMaterial, long createdAt) {}

    public record BackRecord(long id, String kind, StoredLocation loc, long recordedAt) {}

    public record WarpRecord(String name, StoredLocation loc, String createdBy, long createdAt) {}

    public record MailRecord(long id, UUID toUuid, String fromName, String message, long sentAt, boolean read) {}

    public record BalanceEntry(UUID uuid, String name, double balance) {}

    public record VaultRecord(
            UUID ownerUuid,
            int vaultNumber,
            String customTitle,
            String iconMaterial,
            byte[] contentsBlob,
            int itemCount,
            long updatedAt
    ) {}

    private final File dbFile;
    private final Logger logger;
    private final Object lock = new Object();
    private Connection connection;

    public EssentialsDatabase(File dbFile, Logger logger) {
        this.dbFile = dbFile;
        this.logger = logger != null ? logger : Logger.getLogger("SitakoEssentials");
    }

    public void init() throws SQLException {
        File parent = dbFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver missing", e);
        }
        synchronized (lock) {
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=NORMAL;");
                st.execute("PRAGMA busy_timeout=5000;");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS players (
                            uuid TEXT PRIMARY KEY,
                            name TEXT NOT NULL,
                            balance REAL NOT NULL DEFAULT 0.0,
                            nickname TEXT,
                            tp_toggle INTEGER NOT NULL DEFAULT 1,
                            tp_auto INTEGER NOT NULL DEFAULT 0,
                            pay_toggle INTEGER NOT NULL DEFAULT 1,
                            pay_confirm INTEGER NOT NULL DEFAULT 1,
                            msg_toggle INTEGER NOT NULL DEFAULT 1,
                            social_spy INTEGER NOT NULL DEFAULT 0,
                            god_mode INTEGER NOT NULL DEFAULT 0,
                            fly_enabled INTEGER NOT NULL DEFAULT 0,
                            fly_trail TEXT NOT NULL DEFAULT 'NONE',
                            logout_world TEXT,
                            logout_x REAL DEFAULT 0,
                            logout_y REAL DEFAULT 0,
                            logout_z REAL DEFAULT 0,
                            logout_yaw REAL DEFAULT 0,
                            logout_pitch REAL DEFAULT 0,
                            last_login INTEGER NOT NULL DEFAULT 0,
                            last_logout INTEGER NOT NULL DEFAULT 0,
                            last_ip TEXT
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_players_name ON players(LOWER(name));");
                st.execute("CREATE INDEX IF NOT EXISTS idx_players_bal ON players(balance DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS homes (
                            uuid TEXT NOT NULL,
                            name TEXT NOT NULL,
                            world TEXT NOT NULL,
                            x REAL NOT NULL,
                            y REAL NOT NULL,
                            z REAL NOT NULL,
                            yaw REAL NOT NULL,
                            pitch REAL NOT NULL,
                            icon_material TEXT NOT NULL DEFAULT 'RED_BED',
                            created_at INTEGER NOT NULL,
                            PRIMARY KEY (uuid, name)
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS back_history (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            uuid TEXT NOT NULL,
                            kind TEXT NOT NULL,
                            world TEXT NOT NULL,
                            x REAL NOT NULL,
                            y REAL NOT NULL,
                            z REAL NOT NULL,
                            yaw REAL NOT NULL,
                            pitch REAL NOT NULL,
                            recorded_at INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_back_uuid ON back_history(uuid, id DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS warps (
                            name TEXT PRIMARY KEY,
                            world TEXT NOT NULL,
                            x REAL NOT NULL,
                            y REAL NOT NULL,
                            z REAL NOT NULL,
                            yaw REAL NOT NULL,
                            pitch REAL NOT NULL,
                            created_by TEXT NOT NULL,
                            created_at INTEGER NOT NULL
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS mail (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            to_uuid TEXT NOT NULL,
                            from_name TEXT NOT NULL,
                            message TEXT NOT NULL,
                            sent_at INTEGER NOT NULL,
                            is_read INTEGER NOT NULL DEFAULT 0
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_mail_to ON mail(to_uuid, is_read);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS worth (
                            material TEXT PRIMARY KEY,
                            price REAL NOT NULL
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS meta (
                            k TEXT PRIMARY KEY,
                            v TEXT NOT NULL
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS player_vaults (
                            owner_uuid TEXT NOT NULL,
                            vault_number INTEGER NOT NULL,
                            custom_title TEXT,
                            icon_material TEXT NOT NULL DEFAULT 'CHEST',
                            contents_blob BLOB,
                            item_count INTEGER NOT NULL DEFAULT 0,
                            updated_at INTEGER NOT NULL DEFAULT 0,
                            PRIMARY KEY (owner_uuid, vault_number)
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_vaults_owner ON player_vaults(owner_uuid);");
            }
        }
    }

    public void close() {
        synchronized (lock) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                }
                connection = null;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Meta
    // -------------------------------------------------------------------------

    public String getMeta(String key) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("SELECT v FROM meta WHERE k = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            } catch (SQLException e) {
                return null;
            }
        }
    }

    public void setMeta(String key, String value) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO meta (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v")) {
                ps.setString(1, key);
                ps.setString(2, value);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save meta " + key, e);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Players & Economy
    // -------------------------------------------------------------------------

    public PlayerProfile loadPlayer(UUID uuid) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM players WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return readProfile(rs);
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to load player " + uuid, e);
            }
            return null;
        }
    }

    public PlayerProfile loadPlayerByName(String name) {
        if (name == null || name.isBlank()) return null;
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT * FROM players WHERE LOWER(name) = LOWER(?) LIMIT 1")) {
                ps.setString(1, name.trim());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return readProfile(rs);
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to load player by name " + name, e);
            }
            return null;
        }
    }

    private static PlayerProfile readProfile(ResultSet rs) throws SQLException {
        String lw = rs.getString("logout_world");
        StoredLocation logoutLoc = (lw != null && !lw.isEmpty())
                ? new StoredLocation(lw, rs.getDouble("logout_x"), rs.getDouble("logout_y"),
                rs.getDouble("logout_z"), rs.getFloat("logout_yaw"), rs.getFloat("logout_pitch"))
                : null;
        return new PlayerProfile(
                UUID.fromString(rs.getString("uuid")),
                rs.getString("name"),
                rs.getDouble("balance"),
                rs.getString("nickname"),
                rs.getInt("tp_toggle") != 0,
                rs.getInt("tp_auto") != 0,
                rs.getInt("pay_toggle") != 0,
                rs.getInt("pay_confirm") != 0,
                rs.getInt("msg_toggle") != 0,
                rs.getInt("social_spy") != 0,
                rs.getInt("god_mode") != 0,
                rs.getInt("fly_enabled") != 0,
                rs.getString("fly_trail") != null ? rs.getString("fly_trail") : "NONE",
                logoutLoc,
                rs.getLong("last_login"),
                rs.getLong("last_logout"),
                rs.getString("last_ip")
        );
    }

    public void savePlayer(PlayerProfile p) {
        synchronized (lock) {
            String sql = """
                    INSERT INTO players (
                        uuid, name, balance, nickname, tp_toggle, tp_auto, pay_toggle, pay_confirm,
                        msg_toggle, social_spy, god_mode, fly_enabled, fly_trail,
                        logout_world, logout_x, logout_y, logout_z, logout_yaw, logout_pitch,
                        last_login, last_logout, last_ip
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(uuid) DO UPDATE SET
                        name = excluded.name,
                        balance = excluded.balance,
                        nickname = excluded.nickname,
                        tp_toggle = excluded.tp_toggle,
                        tp_auto = excluded.tp_auto,
                        pay_toggle = excluded.pay_toggle,
                        pay_confirm = excluded.pay_confirm,
                        msg_toggle = excluded.msg_toggle,
                        social_spy = excluded.social_spy,
                        god_mode = excluded.god_mode,
                        fly_enabled = excluded.fly_enabled,
                        fly_trail = excluded.fly_trail,
                        logout_world = excluded.logout_world,
                        logout_x = excluded.logout_x,
                        logout_y = excluded.logout_y,
                        logout_z = excluded.logout_z,
                        logout_yaw = excluded.logout_yaw,
                        logout_pitch = excluded.logout_pitch,
                        last_login = excluded.last_login,
                        last_logout = excluded.last_logout,
                        last_ip = excluded.last_ip
                    """;
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, p.uuid().toString());
                ps.setString(2, p.name());
                ps.setDouble(3, p.balance());
                ps.setString(4, p.nickname());
                ps.setInt(5, p.tpToggle() ? 1 : 0);
                ps.setInt(6, p.tpAuto() ? 1 : 0);
                ps.setInt(7, p.payToggle() ? 1 : 0);
                ps.setInt(8, p.payConfirm() ? 1 : 0);
                ps.setInt(9, p.msgToggle() ? 1 : 0);
                ps.setInt(10, p.socialSpy() ? 1 : 0);
                ps.setInt(11, p.godMode() ? 1 : 0);
                ps.setInt(12, p.flyEnabled() ? 1 : 0);
                ps.setString(13, p.flyTrail() != null ? p.flyTrail() : "NONE");
                if (p.logoutLocation() != null) {
                    ps.setString(14, p.logoutLocation().world());
                    ps.setDouble(15, p.logoutLocation().x());
                    ps.setDouble(16, p.logoutLocation().y());
                    ps.setDouble(17, p.logoutLocation().z());
                    ps.setFloat(18, p.logoutLocation().yaw());
                    ps.setFloat(19, p.logoutLocation().pitch());
                } else {
                    ps.setString(14, null);
                    ps.setDouble(15, 0);
                    ps.setDouble(16, 0);
                    ps.setDouble(17, 0);
                    ps.setFloat(18, 0);
                    ps.setFloat(19, 0);
                }
                ps.setLong(20, p.lastLogin());
                ps.setLong(21, p.lastLogout());
                ps.setString(22, p.lastIp());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Failed to save player profile " + p.name(), e);
            }
        }
    }

    public void updateBalance(UUID uuid, String name, double balance) {
        synchronized (lock) {
            String sql = """
                    INSERT INTO players (uuid, name, balance) VALUES (?, ?, ?)
                    ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, balance = excluded.balance
                    """;
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name != null ? name : uuid.toString());
                ps.setDouble(3, balance);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Failed to update balance for " + uuid, e);
            }
        }
    }

    public List<BalanceEntry> getTopBalances(int limit, int offset) {
        List<BalanceEntry> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT uuid, name, balance FROM players ORDER BY balance DESC LIMIT ? OFFSET ?")) {
                ps.setInt(1, limit);
                ps.setInt(2, offset);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new BalanceEntry(
                                UUID.fromString(rs.getString(1)),
                                rs.getString(2),
                                rs.getDouble(3)
                        ));
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to query baltop", e);
            }
        }
        return out;
    }

    public double getTotalEconomyBalance() {
        synchronized (lock) {
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COALESCE(SUM(balance), 0.0) FROM players")) {
                return rs.next() ? rs.getDouble(1) : 0.0;
            } catch (SQLException e) {
                return 0.0;
            }
        }
    }

    public int getPlayerCount() {
        synchronized (lock) {
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM players")) {
                return rs.next() ? rs.getInt(1) : 0;
            } catch (SQLException e) {
                return 0;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Homes
    // -------------------------------------------------------------------------

    public void saveHome(UUID uuid, String homeName, StoredLocation loc, String iconMaterial) {
        String norm = homeName.trim().toLowerCase(Locale.ROOT);
        synchronized (lock) {
            String sql = """
                    INSERT INTO homes (uuid, name, world, x, y, z, yaw, pitch, icon_material, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(uuid, name) DO UPDATE SET
                        world = excluded.world,
                        x = excluded.x,
                        y = excluded.y,
                        z = excluded.z,
                        yaw = excluded.yaw,
                        pitch = excluded.pitch,
                        icon_material = excluded.icon_material
                    """;
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, norm);
                ps.setString(3, loc.world());
                ps.setDouble(4, loc.x());
                ps.setDouble(5, loc.y());
                ps.setDouble(6, loc.z());
                ps.setFloat(7, loc.yaw());
                ps.setFloat(8, loc.pitch());
                ps.setString(9, iconMaterial != null ? iconMaterial : "RED_BED");
                ps.setLong(10, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Failed to save home " + norm + " for " + uuid, e);
            }
        }
    }

    public boolean updateHomeIcon(UUID uuid, String homeName, String iconMaterial) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE homes SET icon_material = ? WHERE uuid = ? AND name = ?")) {
                ps.setString(1, iconMaterial);
                ps.setString(2, uuid.toString());
                ps.setString(3, homeName.trim().toLowerCase(Locale.ROOT));
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                return false;
            }
        }
    }

    public boolean deleteHome(UUID uuid, String homeName) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "DELETE FROM homes WHERE uuid = ? AND name = ?")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, homeName.trim().toLowerCase(Locale.ROOT));
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                return false;
            }
        }
    }

    public boolean renameHome(UUID uuid, String oldName, String newName) {
        String o = oldName.trim().toLowerCase(Locale.ROOT);
        String n = newName.trim().toLowerCase(Locale.ROOT);
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE homes SET name = ? WHERE uuid = ? AND name = ?")) {
                ps.setString(1, n);
                ps.setString(2, uuid.toString());
                ps.setString(3, o);
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                return false;
            }
        }
    }

    public HomeRecord getHome(UUID uuid, String homeName) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT name, world, x, y, z, yaw, pitch, icon_material, created_at FROM homes WHERE uuid = ? AND name = ?")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, homeName.trim().toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new HomeRecord(
                                rs.getString(1),
                                new StoredLocation(rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                        rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)),
                                rs.getString(8),
                                rs.getLong(9)
                        );
                    }
                }
            } catch (SQLException ignored) {
            }
            return null;
        }
    }

    public List<HomeRecord> listHomes(UUID uuid) {
        List<HomeRecord> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT name, world, x, y, z, yaw, pitch, icon_material, created_at FROM homes WHERE uuid = ? ORDER BY name ASC")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new HomeRecord(
                                rs.getString(1),
                                new StoredLocation(rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                        rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)),
                                rs.getString(8),
                                rs.getLong(9)
                        ));
                    }
                }
            } catch (SQLException ignored) {
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Multi-History /back
    // -------------------------------------------------------------------------

    public void pushBackLocation(UUID uuid, String kind, StoredLocation loc, int maxHistory) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO back_history (uuid, kind, world, x, y, z, yaw, pitch, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, kind);
                ps.setString(3, loc.world());
                ps.setDouble(4, loc.x());
                ps.setDouble(5, loc.y());
                ps.setDouble(6, loc.z());
                ps.setFloat(7, loc.yaw());
                ps.setFloat(8, loc.pitch());
                ps.setLong(9, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to push back history for " + uuid, e);
            }
            // Trim older entries beyond maxHistory
            try (PreparedStatement trim = connection.prepareStatement("""
                    DELETE FROM back_history WHERE uuid = ? AND id NOT IN (
                        SELECT id FROM back_history WHERE uuid = ? ORDER BY id DESC LIMIT ?
                    )
                    """)) {
                trim.setString(1, uuid.toString());
                trim.setString(2, uuid.toString());
                trim.setInt(3, Math.max(1, maxHistory));
                trim.executeUpdate();
            } catch (SQLException ignored) {
            }
        }
    }

    public List<BackRecord> getBackHistory(UUID uuid, int limit) {
        List<BackRecord> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, kind, world, x, y, z, yaw, pitch, recorded_at FROM back_history WHERE uuid = ? ORDER BY id DESC LIMIT ?")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new BackRecord(
                                rs.getLong(1),
                                rs.getString(2),
                                new StoredLocation(rs.getString(3), rs.getDouble(4), rs.getDouble(5),
                                        rs.getDouble(6), rs.getFloat(7), rs.getFloat(8)),
                                rs.getLong(9)
                        ));
                    }
                }
            } catch (SQLException ignored) {
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Warps
    // -------------------------------------------------------------------------

    public void saveWarp(String name, StoredLocation loc, String createdBy) {
        String norm = name.trim().toLowerCase(Locale.ROOT);
        synchronized (lock) {
            String sql = """
                    INSERT INTO warps (name, world, x, y, z, yaw, pitch, created_by, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(name) DO UPDATE SET
                        world = excluded.world,
                        x = excluded.x,
                        y = excluded.y,
                        z = excluded.z,
                        yaw = excluded.yaw,
                        pitch = excluded.pitch,
                        created_by = excluded.created_by,
                        created_at = excluded.created_at
                    """;
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, norm);
                ps.setString(2, loc.world());
                ps.setDouble(3, loc.x());
                ps.setDouble(4, loc.y());
                ps.setDouble(5, loc.z());
                ps.setFloat(6, loc.yaw());
                ps.setFloat(7, loc.pitch());
                ps.setString(8, createdBy);
                ps.setLong(9, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Failed to save warp " + norm, e);
            }
        }
    }

    public boolean deleteWarp(String name) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM warps WHERE name = ?")) {
                ps.setString(1, name.trim().toLowerCase(Locale.ROOT));
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                return false;
            }
        }
    }

    public WarpRecord getWarp(String name) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT name, world, x, y, z, yaw, pitch, created_by, created_at FROM warps WHERE name = ?")) {
                ps.setString(1, name.trim().toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new WarpRecord(
                                rs.getString(1),
                                new StoredLocation(rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                        rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)),
                                rs.getString(8),
                                rs.getLong(9)
                        );
                    }
                }
            } catch (SQLException ignored) {
            }
            return null;
        }
    }

    public List<WarpRecord> listWarps() {
        List<WarpRecord> out = new ArrayList<>();
        synchronized (lock) {
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT name, world, x, y, z, yaw, pitch, created_by, created_at FROM warps ORDER BY name ASC")) {
                while (rs.next()) {
                    out.add(new WarpRecord(
                            rs.getString(1),
                            new StoredLocation(rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                    rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)),
                            rs.getString(8),
                            rs.getLong(9)
                    ));
                }
            } catch (SQLException ignored) {
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Mail
    // -------------------------------------------------------------------------

    public void sendMail(UUID toUuid, String fromName, String message) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO mail (to_uuid, from_name, message, sent_at, is_read) VALUES (?, ?, ?, ?, 0)")) {
                ps.setString(1, toUuid.toString());
                ps.setString(2, fromName);
                ps.setString(3, message);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to send mail", e);
            }
        }
    }

    public List<MailRecord> getMail(UUID toUuid) {
        List<MailRecord> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, to_uuid, from_name, message, sent_at, is_read FROM mail WHERE to_uuid = ? ORDER BY id DESC LIMIT 50")) {
                ps.setString(1, toUuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new MailRecord(
                                rs.getLong(1),
                                UUID.fromString(rs.getString(2)),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getLong(5),
                                rs.getInt(6) != 0
                        ));
                    }
                }
            } catch (SQLException ignored) {
            }
        }
        return out;
    }

    public int countUnreadMail(UUID toUuid) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT COUNT(*) FROM mail WHERE to_uuid = ? AND is_read = 0")) {
                ps.setString(1, toUuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            } catch (SQLException e) {
                return 0;
            }
        }
    }

    public void markAllMailRead(UUID toUuid) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE mail SET is_read = 1 WHERE to_uuid = ?")) {
                ps.setString(1, toUuid.toString());
                ps.executeUpdate();
            } catch (SQLException ignored) {
            }
        }
    }

    public int clearMail(UUID toUuid) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM mail WHERE to_uuid = ?")) {
                ps.setString(1, toUuid.toString());
                return ps.executeUpdate();
            } catch (SQLException e) {
                return 0;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Worth
    // -------------------------------------------------------------------------

    public void setWorth(String material, double price) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO worth (material, price) VALUES (?, ?) ON CONFLICT(material) DO UPDATE SET price = excluded.price")) {
                ps.setString(1, material.trim().toUpperCase(Locale.ROOT));
                ps.setDouble(2, price);
                ps.executeUpdate();
            } catch (SQLException ignored) {
            }
        }
    }

    public Double getWorth(String material) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("SELECT price FROM worth WHERE material = ?")) {
                ps.setString(1, material.trim().toUpperCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getDouble(1) : null;
                }
            } catch (SQLException e) {
                return null;
            }
        }
    }

    public Map<String, Double> listWorth() {
        Map<String, Double> out = new LinkedHashMap<>();
        synchronized (lock) {
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT material, price FROM worth ORDER BY material ASC")) {
                while (rs.next()) {
                    out.put(rs.getString(1), rs.getDouble(2));
                }
            } catch (SQLException ignored) {
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Player Vaults (/pv, /vault)
    // -------------------------------------------------------------------------

    public VaultRecord loadVault(UUID ownerUuid, int vaultNumber) {
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT custom_title, icon_material, contents_blob, item_count, updated_at "
                            + "FROM player_vaults WHERE owner_uuid = ? AND vault_number = ?")) {
                ps.setString(1, ownerUuid.toString());
                ps.setInt(2, vaultNumber);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new VaultRecord(
                                ownerUuid,
                                vaultNumber,
                                rs.getString(1),
                                rs.getString(2),
                                rs.getBytes(3),
                                rs.getInt(4),
                                rs.getLong(5)
                        );
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to load vault #" + vaultNumber + " for " + ownerUuid, e);
            }
        }
        return null;
    }

    public Map<Integer, VaultRecord> listVaults(UUID ownerUuid) {
        Map<Integer, VaultRecord> out = new LinkedHashMap<>();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT vault_number, custom_title, icon_material, item_count, updated_at "
                            + "FROM player_vaults WHERE owner_uuid = ? ORDER BY vault_number ASC")) {
                ps.setString(1, ownerUuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int num = rs.getInt(1);
                        out.put(num, new VaultRecord(
                                ownerUuid,
                                num,
                                rs.getString(2),
                                rs.getString(3),
                                null,
                                rs.getInt(4),
                                rs.getLong(5)
                        ));
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to list vaults for " + ownerUuid, e);
            }
        }
        return out;
    }

    public void saveVaultContents(UUID ownerUuid, int vaultNumber, byte[] contentsBlob, int itemCount) {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO player_vaults (owner_uuid, vault_number, icon_material, contents_blob, item_count, updated_at)
                    VALUES (?, ?, 'CHEST', ?, ?, ?)
                    ON CONFLICT(owner_uuid, vault_number) DO UPDATE SET
                        contents_blob = excluded.contents_blob,
                        item_count = excluded.item_count,
                        updated_at = excluded.updated_at
                    """)) {
                ps.setString(1, ownerUuid.toString());
                ps.setInt(2, vaultNumber);
                ps.setBytes(3, contentsBlob);
                ps.setInt(4, itemCount);
                ps.setLong(5, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Failed to save vault #" + vaultNumber + " for " + ownerUuid, e);
            }
        }
    }

    public void updateVaultTitle(UUID ownerUuid, int vaultNumber, String customTitle) {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO player_vaults (owner_uuid, vault_number, custom_title, icon_material, updated_at)
                    VALUES (?, ?, ?, 'CHEST', ?)
                    ON CONFLICT(owner_uuid, vault_number) DO UPDATE SET
                        custom_title = excluded.custom_title,
                        updated_at = excluded.updated_at
                    """)) {
                ps.setString(1, ownerUuid.toString());
                ps.setInt(2, vaultNumber);
                ps.setString(3, customTitle);
                ps.setLong(4, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to update vault title #" + vaultNumber + " for " + ownerUuid, e);
            }
        }
    }

    public void updateVaultIcon(UUID ownerUuid, int vaultNumber, String iconMaterial) {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            try (PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO player_vaults (owner_uuid, vault_number, icon_material, updated_at)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT(owner_uuid, vault_number) DO UPDATE SET
                        icon_material = excluded.icon_material,
                        updated_at = excluded.updated_at
                    """)) {
                ps.setString(1, ownerUuid.toString());
                ps.setInt(2, vaultNumber);
                ps.setString(3, iconMaterial);
                ps.setLong(4, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to update vault icon #" + vaultNumber + " for " + ownerUuid, e);
            }
        }
    }

    public int countTotalVaults() {
        synchronized (lock) {
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM player_vaults WHERE item_count > 0")) {
                return rs.next() ? rs.getInt(1) : 0;
            } catch (SQLException e) {
                return 0;
            }
        }
    }
}
