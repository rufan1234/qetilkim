package az.katilkim;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.time.Duration;
import java.util.*;

public class GameManager {

    public enum State { WAITING, SELECTING, RUNNING, ENDED }

    private final KatilKim plugin;
    private State state = State.WAITING;

    /** slot numarası -> oyuncu UUID (yönetici tarafından atanır, data.yml'de saklanır) */
    private final Map<Integer, UUID> slots = new TreeMap<>();
    private final Set<UUID> participants = new HashSet<>();
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> killers = new HashSet<>();
    private final Map<UUID, Location> corpses = new HashMap<>();

    private BukkitTask countdownTask;
    private BukkitTask delayedTask;

    public GameManager(KatilKim plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------ Yardımcılar

    public State state() { return state; }
    public Map<Integer, UUID> slots() { return slots; }
    public boolean isParticipant(UUID id) { return participants.contains(id); }
    public boolean isAlive(UUID id) { return alive.contains(id); }
    public boolean isKiller(UUID id) { return killers.contains(id); }
    public Map<UUID, Location> corpses() { return corpses; }

    public int maxSlots() { return Math.max(1, plugin.getConfig().getInt("game.slots", 8)); }

    private Player online(UUID id) { return Bukkit.getPlayer(id); }

    private int slotOf(UUID id) {
        for (Map.Entry<Integer, UUID> e : slots.entrySet()) {
            if (e.getValue().equals(id)) return e.getKey();
        }
        return -1;
    }

    private void forParticipants(java.util.function.Consumer<Player> action) {
        for (UUID id : new ArrayList<>(participants)) {
            Player p = online(id);
            if (p != null) action.accept(p);
        }
    }

    private void play(Player p, String soundKey) {
        String s = plugin.getConfig().getString("sounds." + soundKey, "");
        if (s.isEmpty()) return;
        p.playSound(p.getLocation(), s, 1.0f, 1.0f);
    }

    private Title.Times times(int inTicks, int stayTicks, int outTicks) {
        return Title.Times.times(Duration.ofMillis(inTicks * 50L), Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(outTicks * 50L));
    }

    // ------------------------------------------------------------ Slot sistemi

    public void loadSlots() {
        slots.clear();
        ConfigurationSection sec = plugin.data().raw().getConfigurationSection("arena.slots");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            try {
                int slot = Integer.parseInt(key);
                UUID id = UUID.fromString(Objects.requireNonNull(sec.getString(key)));
                if (slot >= 1 && slot <= maxSlots()) slots.put(slot, id);
            } catch (Exception ignored) {
                plugin.getLogger().warning("Geçersiz slot kaydı: " + key);
            }
        }
    }

    private void saveSlots() {
        plugin.data().raw().set("arena.slots", null);
        for (Map.Entry<Integer, UUID> e : slots.entrySet()) {
            plugin.data().raw().set("arena.slots." + e.getKey(), e.getValue().toString());
        }
        plugin.data().save();
    }

    /** @return null başarılıysa, aksi halde mesaj anahtarı */
    public String assignSlot(int slot, Player p) {
        if (state != State.WAITING) return "game-running";
        if (slot < 1 || slot > maxSlots()) return "invalid-slot";
        UUID occupant = slots.get(slot);
        if (occupant != null && !occupant.equals(p.getUniqueId())) return "slot-taken";
        int old = slotOf(p.getUniqueId());
        if (old != -1) slots.remove(old);
        slots.put(slot, p.getUniqueId());
        saveSlots();
        Location lobby = plugin.data().getLoc("arena.lobby." + slot);
        if (lobby != null) p.teleport(lobby);
        return null;
    }

    public boolean removeSlot(int slot) {
        if (state != State.WAITING) return false;
        UUID removed = slots.remove(slot);
        if (removed == null) return false;
        saveSlots();
        return true;
    }

    public int firstFreeSlot() {
        for (int i = 1; i <= maxSlots(); i++) if (!slots.containsKey(i)) return i;
        return -1;
    }

    public boolean leave(Player p) {
        int s = slotOf(p.getUniqueId());
        if (s == -1) return false;
        if (state == State.WAITING) {
            slots.remove(s);
            saveSlots();
        } else {
            handleQuit(p);
            slots.remove(s);
            saveSlots();
        }
        return true;
    }

    // ------------------------------------------------------------ Başlatma

    /** @return null başarılıysa, aksi halde {mesajAnahtarı, ...değişken çiftleri} */
    public String[] tryStart() {
        if (state != State.WAITING) return new String[]{"not-waiting", "state", state.name()};
        if (!plugin.data().arenaExists()) return new String[]{"arena-missing"};

        List<Integer> noLobby = new ArrayList<>();
        int count = 0;
        for (Map.Entry<Integer, UUID> e : slots.entrySet()) {
            if (online(e.getValue()) == null) continue;
            count++;
            if (plugin.data().getLoc("arena.lobby." + e.getKey()) == null) noLobby.add(e.getKey());
        }
        int min = plugin.getConfig().getInt("game.min-players", 2);
        if (count < Math.max(2, min)) {
            return new String[]{"need-players", "min", String.valueOf(Math.max(2, min)), "count", String.valueOf(count)};
        }
        // Lobi koordinatı eksik olsa da oyun başlatılabilir; uyarı için bilgi veriyoruz
        if (!noLobby.isEmpty()) {
            plugin.getLogger().warning("Lobi koordinatı olmayan slotlar: " + noLobby);
        }
        startSelection();
        return null;
    }

    private void startSelection() {
        state = State.SELECTING;
        participants.clear();
        alive.clear();
        killers.clear();
        corpses.clear();

        for (Map.Entry<Integer, UUID> e : slots.entrySet()) {
            Player p = online(e.getValue());
            if (p == null) continue;
            participants.add(p.getUniqueId());
            p.setGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            Location loc = plugin.data().getLoc("arena.selection." + e.getKey());
            if (loc != null) p.teleport(loc);
        }

        final int total = Math.max(3, plugin.getConfig().getInt("game.selection-countdown", 10));
        countdownTask = new BukkitRunnable() {
            int t = total;

            @Override
            public void run() {
                if (state != State.SELECTING) { cancel(); return; }
                if (t <= 0) {
                    cancel();
                    pickKillers();
                    return;
                }
                showCount(t, total);
                t--;
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    private void showCount(int t, int total) {
        NamedTextColor color = t > total * 0.6 ? NamedTextColor.GREEN
                : t > total * 0.3 ? NamedTextColor.YELLOW : NamedTextColor.RED;
        Component main = Component.text(String.valueOf(t), color, TextDecoration.BOLD);
        Component sub = plugin.msg("selecting-title");

        int filled = (int) Math.round(20.0 * (total - t) / total);
        Component bar = Component.text("█".repeat(filled), color)
                .append(Component.text("░".repeat(20 - filled), NamedTextColor.DARK_GRAY));

        forParticipants(p -> {
            p.showTitle(Title.title(main, sub, times(0, 25, 5)));
            p.sendActionBar(bar);
            play(p, t <= 3 ? "countdown-final" : "countdown-tick");
            if (t <= 3) {
                p.spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 25, 0.6, 0.8, 0.6, 0.02);
            }
        });
    }

    private void pickKillers() {
        List<Player> pool = new ArrayList<>();
        forParticipants(pool::add);
        if (pool.size() < 2) { abort(); return; }

        Collections.shuffle(pool);
        int wanted = Math.max(1, plugin.getConfig().getInt("game.killers", 1));
        int count = Math.min(wanted, pool.size() - 1);
        for (int i = 0; i < count; i++) killers.add(pool.get(i).getUniqueId());

        forParticipants(p -> {
            p.showTitle(Title.title(plugin.msg("selected-title"), Component.empty(), times(5, 35, 10)));
            play(p, "selection-done");
        });

        delayedTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (state != State.SELECTING) return;
            applyRoleScoreboards();
            forParticipants(p -> {
                boolean k = killers.contains(p.getUniqueId());
                p.showTitle(Title.title(
                        plugin.msg(k ? "you-killer-title" : "you-innocent-title"),
                        plugin.msg(k ? "you-killer-subtitle" : "you-innocent-subtitle"),
                        times(5, 50, 10)));
            });
            delayedTask = Bukkit.getScheduler().runTaskLater(plugin, this::beginGame, 70L);
        }, 50L);
    }

    /** Katiller kendi scoreboard'larında diğer katilleri kırmızı görür; masumlar normal görür. */
    private void applyRoleScoreboards() {
        for (UUID id : killers) {
            Player kp = online(id);
            if (kp == null) continue;
            Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
            Team team = sb.registerNewTeam("katil");
            team.color(NamedTextColor.RED);
            for (UUID other : killers) {
                Player op = online(other);
                if (op != null) team.addEntry(op.getName());
            }
            kp.setScoreboard(sb);
        }
    }

    private void beginGame() {
        if (state != State.SELECTING) return;
        alive.clear();
        forParticipants(p -> alive.add(p.getUniqueId()));
        if (alive.size() < 2) { abort(); return; }
        state = State.RUNNING;

        for (Map.Entry<Integer, UUID> e : slots.entrySet()) {
            Player p = online(e.getValue());
            if (p == null || !alive.contains(p.getUniqueId())) continue;
            p.setGameMode(GameMode.SURVIVAL);
            p.setHealth(Objects.requireNonNull(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)).getValue());
            p.setFoodLevel(20);
            Location spawn = plugin.data().getLoc("arena.spawn." + e.getKey());
            if (spawn != null) p.teleport(spawn);
            p.showTitle(Title.title(plugin.msg("game-start-title"), plugin.msg("game-start-subtitle"), times(5, 40, 10)));
            play(p, "game-start");
        }
        checkWin();
    }

    // ------------------------------------------------------------ Oyun içi

    /** Katil bir masumu öldürür. */
    public void kill(Player victim) {
        if (state != State.RUNNING || !alive.remove(victim.getUniqueId())) return;
        corpses.put(victim.getUniqueId(), victim.getLocation().clone());
        victim.setGameMode(GameMode.SPECTATOR);
        victim.showTitle(Title.title(plugin.msg("kill-title"), plugin.msg("kill-subtitle"), times(5, 40, 10)));
        play(victim, "death");
        for (UUID id : alive) {
            Player a = online(id);
            if (a != null) a.hidePlayer(plugin, victim);
        }
        checkWin();
    }

    public void handleQuit(Player p) {
        UUID id = p.getUniqueId();
        if (!participants.contains(id)) return;
        alive.remove(id);
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        if (state == State.SELECTING) {
            participants.remove(id);
            if (participants.size() < 2) abort();
        } else if (state == State.RUNNING) {
            checkWin();
        }
    }

    public void checkWin() {
        if (state != State.RUNNING) return;
        boolean killerAlive = false, innocentAlive = false;
        for (UUID id : alive) {
            if (killers.contains(id)) killerAlive = true; else innocentAlive = true;
        }
        if (!innocentAlive) end(true);
        else if (!killerAlive) end(false);
    }

    public void end(boolean killersWin) {
        if (state != State.RUNNING) return;
        state = State.ENDED;
        Component title = plugin.msg(killersWin ? "killer-win-title" : "innocent-win-title");
        String sound = killersWin ? "killer-win" : "innocent-win";

        forParticipants(p -> {
            p.showTitle(Title.title(title, Component.empty(), times(5, 100, 20)));
            play(p, sound);
            boolean isKiller = killers.contains(p.getUniqueId());
            plugin.data().addStat(p.getUniqueId(), "games");
            if (isKiller == killersWin) plugin.data().addStat(p.getUniqueId(), "wins");
        });

        long delay = Math.max(1, plugin.getConfig().getInt("game.result-screen-seconds", 8)) * 20L;
        delayedTask = Bukkit.getScheduler().runTaskLater(plugin, this::resetToLobby, delay);
    }

    private void abort() {
        forParticipants(p -> plugin.send(p, "aborted"));
        resetToLobby();
    }

    public void forceStop() {
        cancelTasks();
        resetToLobby();
    }

    public void shutdown() {
        cancelTasks();
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            for (Player q : Bukkit.getOnlinePlayers()) p.showPlayer(plugin, q);
        }
    }

    private void cancelTasks() {
        if (countdownTask != null) { countdownTask.cancel(); countdownTask = null; }
        if (delayedTask != null) { delayedTask.cancel(); delayedTask = null; }
    }

    /** Herkesi lobi slotuna geri gönderir ve oyun durumunu temizler. */
    public void resetToLobby() {
        cancelTasks();
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (Player q : Bukkit.getOnlinePlayers()) p.showPlayer(plugin, q);
        }
        for (UUID id : new ArrayList<>(participants)) {
            Player p = online(id);
            if (p == null) continue;
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            p.setGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            int s = slotOf(id);
            if (s != -1) {
                Location lobby = plugin.data().getLoc("arena.lobby." + s);
                if (lobby != null) p.teleport(lobby);
            }
        }
        participants.clear();
        alive.clear();
        killers.clear();
        corpses.clear();
        state = State.WAITING;
    }

    public List<String> statusLines() {
        List<String> out = new ArrayList<>();
        out.add("&7Durum: &e" + state);
        out.add("&7Slotlar: &e" + slots.size() + "&7/&e" + maxSlots());
        for (Map.Entry<Integer, UUID> e : slots.entrySet()) {
            String name = Optional.ofNullable(Bukkit.getOfflinePlayer(e.getValue()).getName()).orElse("?");
            out.add("&8 - &7Slot " + e.getKey() + ": &f" + name);
        }
        if (state == State.RUNNING) {
            out.add("&7Hayatta: &e" + alive.size() + " &7| Katil: &c" + killers.size());
        }
        return out;
    }
}
