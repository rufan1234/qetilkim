package az.katilkim;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.*;

public class CommandHandler implements TabExecutor {

    private static final String ADMIN = "katilkim.admin";
    private static final String PLAY = "katilkim.play";

    /** slot gerektiren konum komutları: alt komut -> data.yml yolu ve görünen ad */
    private static final Map<String, String[]> SLOT_LOCS = new LinkedHashMap<>();
    /** id gerektiren konum komutları */
    private static final Map<String, String[]> ID_LOCS = new LinkedHashMap<>();
    /** tek konumlu komutlar */
    private static final Map<String, String[]> SINGLE_LOCS = new LinkedHashMap<>();

    static {
        SLOT_LOCS.put("setspawn", new String[]{"spawn", "Başlangıç koordinatı"});
        SLOT_LOCS.put("setselection", new String[]{"selection", "Seçim töreni koordinatı"});
        SLOT_LOCS.put("setvote", new String[]{"vote", "Oylama koordinatı"});
        SLOT_LOCS.put("setexecution", new String[]{"execution", "İnfaz koordinatı"});
        ID_LOCS.put("setgenerator", new String[]{"generator", "Jeneratör"});
        ID_LOCS.put("setlight", new String[]{"light", "Işık noktası"});
        ID_LOCS.put("setfishing", new String[]{"fishing", "Balık tutma alanı"});
        SINGLE_LOCS.put("setreport", new String[]{"report", "Report butonu"});
        SINGLE_LOCS.put("settarder", new String[]{"trader", "Tüccar NPC koordinatı"});
        SINGLE_LOCS.put("setescape", new String[]{"escape", "Kaçış kapısı"});
        SINGLE_LOCS.put("setpit", new String[]{"pit", "İnfaz kuyusu"});
    }

    private final KatilKim plugin;

    public CommandHandler(KatilKim plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        switch (cmd.getName().toLowerCase()) {
            case "adamelave" -> slotAdd(s, a);
            case "adamsil" -> slotRemove(s, a);
            case "adamelavetlobby" -> slotLobby(s, a);
            default -> katil(s, a);
        }
        return true;
    }

    // ---------------------------------------------------------------- /adamelave et <slot> <oyuncu>

    private void slotAdd(CommandSender s, String[] a) {
        if (!s.hasPermission(ADMIN)) { plugin.send(s, "no-permission"); return; }
        if (a.length < 3 || !a[0].equalsIgnoreCase("et")) {
            s.sendMessage(plugin.color("&cKullanım: /adamelave et <slot> <oyuncu>"));
            return;
        }
        Integer slot = parseSlot(a[1]);
        if (slot == null) { plugin.send(s, "invalid-slot", "max", String.valueOf(plugin.game().maxSlots())); return; }
        Player target = Bukkit.getPlayerExact(a[2]);
        if (target == null) { plugin.send(s, "player-not-found", "player", a[2]); return; }

        String err = plugin.game().assignSlot(slot, target);
        if (err == null) {
            plugin.send(s, "slot-added", "player", target.getName(), "slot", String.valueOf(slot));
            plugin.send(target, "joined", "slot", String.valueOf(slot));
        } else if (err.equals("slot-taken")) {
            UUID id = plugin.game().slots().get(slot);
            String n = id == null ? "?" : Optional.ofNullable(Bukkit.getOfflinePlayer(id).getName()).orElse("?");
            plugin.send(s, err, "slot", String.valueOf(slot), "player", n);
        } else {
            plugin.send(s, err, "max", String.valueOf(plugin.game().maxSlots()));
        }
    }

    // ---------------------------------------------------------------- /adamsil <slot>

    private void slotRemove(CommandSender s, String[] a) {
        if (!s.hasPermission(ADMIN)) { plugin.send(s, "no-permission"); return; }
        if (a.length < 1) { s.sendMessage(plugin.color("&cKullanım: /adamsil <slot>")); return; }
        Integer slot = parseSlot(a[0]);
        if (slot == null) { plugin.send(s, "invalid-slot", "max", String.valueOf(plugin.game().maxSlots())); return; }
        if (plugin.game().removeSlot(slot)) plugin.send(s, "slot-removed", "slot", String.valueOf(slot));
        else plugin.send(s, "slot-empty", "slot", String.valueOf(slot));
    }

    // ---------------------------------------------------------------- /adamelavetlobby player <slot>

    private void slotLobby(CommandSender s, String[] a) {
        if (!s.hasPermission(ADMIN)) { plugin.send(s, "no-permission"); return; }
        if (!(s instanceof Player p)) { plugin.send(s, "player-only"); return; }
        if (a.length < 2 || !a[0].equalsIgnoreCase("player")) {
            s.sendMessage(plugin.color("&cKullanım: /adamelavetlobby player <slot>"));
            return;
        }
        Integer slot = parseSlot(a[1]);
        if (slot == null) { plugin.send(s, "invalid-slot", "max", String.valueOf(plugin.game().maxSlots())); return; }
        plugin.data().setLoc("arena.lobby." + slot, p.getLocation());
        plugin.send(s, "lobby-set", "slot", String.valueOf(slot));
    }

    // ---------------------------------------------------------------- /katil ...

    private void katil(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase();
        GameManager g = plugin.game();

        switch (sub) {
            case "help" -> help(s);
            case "join" -> {
                if (!s.hasPermission(PLAY)) { plugin.send(s, "no-permission"); return; }
                if (!(s instanceof Player p)) { plugin.send(s, "player-only"); return; }
                if (g.state() != GameManager.State.WAITING) { plugin.send(s, "game-running"); return; }
                if (g.slots().containsValue(p.getUniqueId())) { plugin.send(s, "already-in"); return; }
                int free = g.firstFreeSlot();
                if (free == -1) { plugin.send(s, "game-full"); return; }
                g.assignSlot(free, p);
                plugin.send(s, "joined", "slot", String.valueOf(free));
            }
            case "leave" -> {
                if (!(s instanceof Player p)) { plugin.send(s, "player-only"); return; }
                if (g.leave(p)) plugin.send(s, "left"); else plugin.send(s, "not-in");
            }
            case "create" -> {
                if (!admin(s)) return;
                plugin.data().createArena();
                plugin.send(s, "arena-created");
            }
            case "delete" -> {
                if (!admin(s)) return;
                g.forceStop();
                plugin.data().deleteArena();
                g.slots().clear();
                plugin.send(s, "arena-deleted");
            }
            case "start" -> {
                if (!admin(s)) return;
                String[] err = g.tryStart();
                if (err == null) plugin.send(s, "start-ok");
                else plugin.send(s, err[0], Arrays.copyOfRange(err, 1, err.length));
            }
            case "stop" -> {
                if (!admin(s)) return;
                g.forceStop();
                plugin.send(s, "stopped");
            }
            case "reset" -> {
                if (!admin(s)) return;
                g.forceStop();
                plugin.send(s, "reset-done");
            }
            case "reload" -> {
                if (!admin(s)) return;
                plugin.reloadAll();
                plugin.send(s, "reloaded");
            }
            case "status" -> {
                if (!admin(s)) return;
                for (String line : g.statusLines()) s.sendMessage(plugin.color(line));
            }
            default -> {
                if (SLOT_LOCS.containsKey(sub)) setSlotLoc(s, sub, a);
                else if (ID_LOCS.containsKey(sub)) setIdLoc(s, sub, a);
                else if (SINGLE_LOCS.containsKey(sub)) setSingleLoc(s, sub);
                else plugin.send(s, "unknown-sub");
            }
        }
    }

    private void setSlotLoc(CommandSender s, String sub, String[] a) {
        if (!admin(s)) return;
        if (!(s instanceof Player p)) { plugin.send(s, "player-only"); return; }
        if (a.length < 2) { s.sendMessage(plugin.color("&cKullanım: /katil " + sub + " <slot>")); return; }
        Integer slot = parseSlot(a[1]);
        if (slot == null) { plugin.send(s, "invalid-slot", "max", String.valueOf(plugin.game().maxSlots())); return; }
        String[] info = SLOT_LOCS.get(sub);
        plugin.data().setLoc("arena." + info[0] + "." + slot, p.getLocation());
        plugin.send(s, "loc-set", "what", info[1] + " (Slot " + slot + ")");
    }

    private void setIdLoc(CommandSender s, String sub, String[] a) {
        if (!admin(s)) return;
        if (!(s instanceof Player p)) { plugin.send(s, "player-only"); return; }
        if (a.length < 2) { s.sendMessage(plugin.color("&cKullanım: /katil " + sub + " <id>")); return; }
        String[] info = ID_LOCS.get(sub);
        plugin.data().setLoc("arena." + info[0] + "." + a[1], p.getLocation());
        plugin.send(s, "loc-set", "what", info[1] + " (" + a[1] + ")");
    }

    private void setSingleLoc(CommandSender s, String sub) {
        if (!admin(s)) return;
        if (!(s instanceof Player p)) { plugin.send(s, "player-only"); return; }
        String[] info = SINGLE_LOCS.get(sub);
        plugin.data().setLoc("arena." + info[0], p.getLocation());
        plugin.send(s, "loc-set", "what", info[1]);
    }

    private void help(CommandSender s) {
        String[] lines = {
                "&8&m-----&r &cKatil Kim? &8&m-----",
                "&e/katil join &7- Oyuna katıl",
                "&e/katil leave &7- Oyundan ayrıl",
                "&e/katil create|delete|start|stop|reset|reload|status &7- Yönetim",
                "&e/adamelave et <slot> <oyuncu> &7- Oyuncuyu slota ekle",
                "&e/adamsil <slot> &7- Slotu boşalt",
                "&e/adamelavetlobby player <slot> &7- Slot lobi koordinatı",
                "&e/katil setspawn|setselection|setvote|setexecution <slot>",
                "&e/katil setgenerator|setlight|setfishing <id>",
                "&e/katil setreport|settarder|setescape|setpit"
        };
        for (String l : lines) s.sendMessage(plugin.color(l));
    }

    // ---------------------------------------------------------------- yardımcılar

    private boolean admin(CommandSender s) {
        if (s.hasPermission(ADMIN)) return true;
        plugin.send(s, "no-permission");
        return false;
    }

    private Integer parseSlot(String text) {
        try {
            int n = Integer.parseInt(text);
            return n >= 1 && n <= plugin.game().maxSlots() ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- tab completion

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        List<String> slotNums = new ArrayList<>();
        for (int i = 1; i <= plugin.game().maxSlots(); i++) slotNums.add(String.valueOf(i));

        switch (cmd.getName().toLowerCase()) {
            case "adamelave" -> {
                if (!s.hasPermission(ADMIN)) return out;
                if (a.length == 1) out.add("et");
                else if (a.length == 2) out.addAll(slotNums);
                else if (a.length == 3) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            }
            case "adamsil" -> {
                if (s.hasPermission(ADMIN) && a.length == 1) out.addAll(slotNums);
            }
            case "adamelavetlobby" -> {
                if (!s.hasPermission(ADMIN)) return out;
                if (a.length == 1) out.add("player");
                else if (a.length == 2) out.addAll(slotNums);
            }
            default -> {
                if (a.length == 1) {
                    out.addAll(List.of("help", "join", "leave"));
                    if (s.hasPermission(ADMIN)) {
                        out.addAll(List.of("create", "delete", "start", "stop", "reload", "reset", "status"));
                        out.addAll(SLOT_LOCS.keySet());
                        out.addAll(ID_LOCS.keySet());
                        out.addAll(SINGLE_LOCS.keySet());
                    }
                } else if (a.length == 2 && s.hasPermission(ADMIN)) {
                    String sub = a[0].toLowerCase();
                    if (SLOT_LOCS.containsKey(sub)) out.addAll(slotNums);
                    else if (ID_LOCS.containsKey(sub)) out.addAll(List.of("1", "2", "3"));
                }
            }
        }
        String prefix = a.length == 0 ? "" : a[a.length - 1].toLowerCase();
        out.removeIf(x -> !x.toLowerCase().startsWith(prefix));
        return out;
    }
}
