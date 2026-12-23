package fx;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class PostFx extends JavaPlugin implements Listener {
    private NamespacedKey fakeKey;   // метка нашего "шлема"
    private NamespacedKey savedKey;  // сохранённый настоящий шлем

    @Override
    public void onEnable() {
        fakeKey = new NamespacedKey(this, "overlay");
        savedKey = new NamespacedKey(this, "helmet");
        getServer().getPluginManager().registerEvents(this, this);
        try {
            createPack();
        } catch (IOException e) {
            getLogger().severe("Не удалось создать ресурспак: " + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        Bukkit.getOnlinePlayers().forEach(this::clear);
    }

    private void createPack() throws IOException {
        Files.createDirectories(getDataFolder().toPath());
        Path zip = getDataFolder().toPath().resolve("postfx-pack.zip");
        try (OutputStream os = Files.newOutputStream(zip);
             ZipOutputStream out = new ZipOutputStream(os)) {
            add(out, "pack.mcmeta",
                "{\"pack\":{\"description\":\"PostFx blur\",\"min_format\":75,\"max_format\":75}}"
                    .getBytes(StandardCharsets.UTF_8));
            add(out, "assets/postfx/textures/misc/blur.png", texture());
        }
        getLogger().info("Ресурспак создан: " + zip);
    }

    // Мутное "запотевшее стекло"
    private static byte[] texture() throws IOException {
        BufferedImage img = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int x = 0; x < 256; x++) {
            for (int y = 0; y < 256; y++) {
                int alpha = 90 + random.nextInt(70); // прозрачность 0-255
                int gray = 180 + random.nextInt(50);
                img.setRGB(x, y, alpha << 24 | gray << 16 | gray << 8 | gray);
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(img, "png", bytes);
        return bytes.toByteArray();
    }

    private static void add(ZipOutputStream out, String name, byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) return false;
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1])
                : sender instanceof Player p ? p : null;
        if (target == null) {
            sender.sendMessage("Игрок не найден");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "blur" -> apply(target);
            case "clear" -> clear(target);
            default -> { return false; }
        }
        return true;
    }

    private void apply(Player p) {
        ItemStack helmet = p.getInventory().getHelmet();
        if (isFake(helmet)) return;
        byte[] saved = helmet == null || helmet.getType().isAir()
                ? new byte[0] : helmet.serializeAsBytes();
        p.getPersistentDataContainer().set(savedKey, PersistentDataType.BYTE_ARRAY, saved);
        p.getInventory().setHelmet(createOverlay());
    }

    private ItemStack createOverlay() {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(NamespacedKey.minecraft("air"));
        EquippableComponent equippable = meta.getEquippable();
        equippable.setSlot(EquipmentSlot.HEAD);
        equippable.setCameraOverlay(new NamespacedKey("postfx", "misc/blur"));
        equippable.setSwappable(false);
        meta.setEquippable(equippable);
        meta.addEnchant(Enchantment.BINDING_CURSE, 1, true);
        meta.getPersistentDataContainer().set(fakeKey, PersistentDataType.BOOLEAN, true);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isFake(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(fakeKey);
    }

    private ItemStack savedHelmet(Player p) {
        byte[] data = p.getPersistentDataContainer().get(savedKey, PersistentDataType.BYTE_ARRAY);
        return data == null || data.length == 0 ? null : ItemStack.deserializeBytes(data);
    }

    private void clear(Player p) {
        if (!isFake(p.getInventory().getHelmet())) return;
        p.getInventory().setHelmet(savedHelmet(p));
        p.getPersistentDataContainer().remove(savedKey);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (isFake(e.getCurrentItem())) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        if (e.getKeepInventory()) {
            clear(p);
            return;
        }
        if (e.getDrops().removeIf(this::isFake) | isFake(p.getInventory().getHelmet())) {
            ItemStack real = savedHelmet(p);
            if (real != null) e.getDrops().add(real);
            p.getInventory().setHelmet(null);
            p.getPersistentDataContainer().remove(savedKey);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clear(e.getPlayer());
    }

    // На случай падения сервера во время эффекта
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        clear(e.getPlayer());
    }
}
