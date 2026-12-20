package es.vidas;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class VidasPlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final int MAX_VIDAS = 4;
    private static final long RETRASO_BANEO_TICKS = 6 * 20L;
    private static final String CORAZON = "❤ ";

    private final Map<UUID, Integer> vidas = new HashMap<>();
    private final Map<UUID, BukkitTask> baneosPendientes = new HashMap<>();
    private File archivo;

    @Override
    public void onEnable() {
        archivo = new File(getDataFolder(), "vidas.yml");
        cargar();

        Bukkit.getPluginManager().registerEvents(this, this);
        var cmd = getCommand("vidas");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        // Se reenvía cada 10 ticks para que la barra de acción permanezca fija.
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendActionBar(construirCorazones(getVidas(p.getUniqueId())));
            }
        }, 0L, 10L);
    }

    @Override
    public void onDisable() {
        guardar();
    }

    // ---------------------------------------------------------------- Datos

    private int getVidas(UUID id) {
        return vidas.getOrDefault(id, MAX_VIDAS);
    }

    private void cargar() {
        if (!archivo.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(archivo);
        for (String key : yaml.getKeys(false)) {
            try {
                vidas.put(UUID.fromString(key), Math.max(0, Math.min(MAX_VIDAS, yaml.getInt(key))));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void guardar() {
        YamlConfiguration yaml = new YamlConfiguration();
        vidas.forEach((id, n) -> yaml.set(id.toString(), n));
        try {
            getDataFolder().mkdirs();
            yaml.save(archivo);
        } catch (IOException e) {
            getLogger().severe("No se pudo guardar vidas.yml: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- Lógica

    private void setVidas(UUID id, int cantidad) {
        vidas.put(id, cantidad);
        guardar();

        if (cantidad == 0) {
            programarBaneo(id);
        } else {
            BukkitTask tarea = baneosPendientes.remove(id);
            if (tarea != null) tarea.cancel();
        }
    }

    private void programarBaneo(UUID id) {
        if (baneosPendientes.containsKey(id)) return;

        Player online = Bukkit.getPlayer(id);
        if (online != null) {
            online.showTitle(Title.title(
                    Component.text("Sin vidas", NamedTextColor.DARK_RED),
                    Component.text("Serás baneado en 6 segundos", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(500))));
        }

        BukkitTask tarea = Bukkit.getScheduler().runTaskLater(this, () -> {
            baneosPendientes.remove(id);
            if (getVidas(id) > 0) return; // le devolvieron vidas mientras tanto
            banear(id);
        }, RETRASO_BANEO_TICKS);
        baneosPendientes.put(id, tarea);
    }

    @SuppressWarnings("deprecation")
    private void banear(UUID id) {
        OfflinePlayer jugador = Bukkit.getOfflinePlayer(id);
        String motivo = "Te has quedado sin vidas.";
        jugador.ban(motivo, (Date) null, "Vidas");

        Player online = jugador.getPlayer();
        if (online != null) {
            online.kick(Component.text(motivo, NamedTextColor.RED));
        }
    }

    private Component construirCorazones(int disponibles) {
        Component barra = Component.empty();
        for (int i = 0; i < MAX_VIDAS; i++) {
            barra = barra.append(Component.text(CORAZON,
                    i < disponibles ? NamedTextColor.RED : NamedTextColor.BLACK));
        }
        return barra;
    }

    // ---------------------------------------------------------------- Eventos

    @EventHandler
    public void alMorir(PlayerDeathEvent e) {
        UUID id = e.getEntity().getUniqueId();
        int actuales = getVidas(id);
        if (actuales <= 0) return;
        setVidas(id, actuales - 1);
    }

    @EventHandler
    public void alEntrar(PlayerJoinEvent e) {
        // Cubre el caso de un reinicio durante la cuenta atrás de 6 segundos.
        if (getVidas(e.getPlayer().getUniqueId()) == 0) {
            programarBaneo(e.getPlayer().getUniqueId());
        }
    }

    // ---------------------------------------------------------------- Comando

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 3 || !args[0].equalsIgnoreCase("set")) {
            sender.sendMessage(Component.text("Uso: /vidas set <jugador> <cantidad>", NamedTextColor.RED));
            return true;
        }

        OfflinePlayer objetivo = Bukkit.getPlayerExact(args[1]);
        if (objetivo == null) objetivo = Bukkit.getOfflinePlayerIfCached(args[1]);
        if (objetivo == null) {
            sender.sendMessage(Component.text("Jugador no encontrado: " + args[1], NamedTextColor.RED));
            return true;
        }

        int cantidad;
        try {
            cantidad = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            sender.sendMessage(Component.text("La cantidad debe ser un número entero.", NamedTextColor.RED));
            return true;
        }
        if (cantidad < 0 || cantidad > MAX_VIDAS) {
            sender.sendMessage(Component.text("La cantidad debe estar entre 0 y " + MAX_VIDAS + ".", NamedTextColor.RED));
            return true;
        }

        setVidas(objetivo.getUniqueId(), cantidad);
        String nombre = objetivo.getName() != null ? objetivo.getName() : args[1];
        sender.sendMessage(Component.text("Vidas de " + nombre + " establecidas en " + cantidad + ".", NamedTextColor.GREEN));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return switch (args.length) {
            case 1 -> "set".startsWith(args[0].toLowerCase()) ? List.of("set") : List.of();
            case 2 -> Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase()))
                    .toList();
            case 3 -> List.of("0", "1", "2", "3", "4");
            default -> List.of();
        };
    }
}
