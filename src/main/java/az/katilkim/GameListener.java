package az.katilkim;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;

public class GameListener implements Listener {

    private final KatilKim plugin;

    public GameListener(KatilKim plugin) {
        this.plugin = plugin;
    }

    private boolean inGame(Player p) {
        return plugin.game().state() != GameManager.State.WAITING && plugin.game().isParticipant(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !inGame(victim)) return;
        e.setCancelled(true);
        if (plugin.game().state() != GameManager.State.RUNNING) return;
        if (!(e.getDamager() instanceof Player attacker)) return;

        GameManager g = plugin.game();
        UUID a = attacker.getUniqueId();
        UUID v = victim.getUniqueId();
        if (g.isAlive(a) && g.isKiller(a) && g.isAlive(v) && !g.isKiller(v)) {
            g.kill(victim);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && inGame(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && inGame(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (inGame(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (inGame(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.game().handleQuit(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        GameManager g = plugin.game();
        if (g.state() != GameManager.State.WAITING) return;
        for (Map.Entry<Integer, UUID> en : g.slots().entrySet()) {
            if (en.getValue().equals(p.getUniqueId())) {
                Location lobby = plugin.data().getLoc("arena.lobby." + en.getKey());
                if (lobby != null) p.teleport(lobby);
                return;
            }
        }
    }
}
