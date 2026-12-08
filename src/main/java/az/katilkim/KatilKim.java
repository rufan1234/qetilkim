package az.katilkim;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public class KatilKim extends JavaPlugin {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private DataStore data;
    private GameManager game;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        data = new DataStore(this);
        game = new GameManager(this);
        game.loadSlots();

        CommandHandler handler = new CommandHandler(this);
        for (String name : new String[]{"katil", "adamelave", "adamsil", "adamelavetlobby"}) {
            PluginCommand cmd = getCommand(name);
            if (cmd == null) {
                getLogger().severe("Komut plugin.yml içinde bulunamadı: " + name);
                continue;
            }
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }
        getServer().getPluginManager().registerEvents(new GameListener(this), this);
        getLogger().info("Katil Kim? yüklendi.");
    }

    @Override
    public void onDisable() {
        if (game != null) game.shutdown();
        if (data != null) data.save();
    }

    public DataStore data() { return data; }
    public GameManager game() { return game; }

    public void reloadAll() {
        reloadConfig();
        data.load();
        game.loadSlots();
    }

    /** config.yml -> messages.<key>, %prefix% ve verilen {anahtar, değer} çiftleri ile. */
    public String raw(String key, String... pairs) {
        String s = getConfig().getString("messages." + key, "&cMesaj eksik: " + key);
        s = s.replace("%prefix%", getConfig().getString("messages.prefix", ""));
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            s = s.replace("%" + pairs[i] + "%", pairs[i + 1]);
        }
        return s;
    }

    public Component msg(String key, String... pairs) {
        return LEGACY.deserialize(raw(key, pairs));
    }

    public Component color(String text) {
        return LEGACY.deserialize(text);
    }

    public void send(CommandSender to, String key, String... pairs) {
        to.sendMessage(msg(key, pairs));
    }
}
