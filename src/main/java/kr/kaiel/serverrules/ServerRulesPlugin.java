package kr.kaiel.serverrules;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.inventory.Inventory;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class ServerRulesPlugin extends JavaPlugin implements Listener {
    private static final int CHEST_MIN_Y = 100;
    private static final int WORK_MIN_Y = 30;
    private static final int CHEST_RADIUS = 2;

    private final Set<String> playerContainers = new HashSet<>();
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        dataFile = new File(getDataFolder(), "placed-containers.yml");
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        data = YamlConfiguration.loadConfiguration(dataFile);
        playerContainers.addAll(data.getStringList("containers"));
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ServerRules enabled. Loaded " + playerContainers.size() + " player containers.");
    }

    @Override
    public void onDisable() {
        saveContainerData();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        Material type = block.getType();

        if (isChestOrBarrel(type)) {
            if (block.getWorld().getEnvironment() != World.Environment.NORMAL) {
                deny(event, "네더와 엔드에는 플레이어 보관함을 설치할 수 없습니다.");
                return;
            }
            if (block.getY() < CHEST_MIN_Y) {
                deny(event, "상자와 통은 Y=100 이상에서만 설치할 수 있습니다.");
                return;
            }
            if (isInsideAnyContainerZone(block.getWorld(), block.getX(), block.getY(), block.getZ())) {
                deny(event, "다른 보관함 주변 2블록 이내에는 블록을 설치할 수 없습니다.");
                return;
            }
            playerContainers.add(key(block));
            saveContainerData();
            return;
        }

        if (isRestrictedWorkBlock(type) && block.getY() < WORK_MIN_Y) {
            deny(event, "이 작업용 블록은 Y=30 이상에서만 설치할 수 있습니다.");
            return;
        }

        if (isInsideAnyContainerZone(block.getWorld(), block.getX(), block.getY(), block.getZ())) {
            deny(event, "플레이어 보관함 주변 반경 2블록에는 블록을 설치할 수 없습니다.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (playerContainers.remove(key(event.getBlock()))) saveContainerData();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        removeExplodedContainers(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        removeExplodedContainers(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block target = event.getBlockClicked().getRelative(event.getBlockFace());
        if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("플레이어 보관함 주변 반경 2블록에는 액체를 설치할 수 없습니다.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLiquidFlow(BlockFromToEvent event) {
        Block target = event.getToBlock();
        if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFallingBlockLand(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock)) return;
        Block target = event.getBlock();
        if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPhysics(BlockPhysicsEvent event) {
        Material type = event.getBlock().getType();
        if ((type == Material.SAND || type == Material.RED_SAND || type == Material.GRAVEL)
                && isInsideAnyContainerZone(event.getBlock().getWorld(), event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (pistonWouldEnterZone(event.getBlocks(), event.getDirection().getModX(), event.getDirection().getModY(), event.getDirection().getModZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (pistonWouldEnterZone(event.getBlocks(), -event.getDirection().getModX(), -event.getDirection().getModY(), -event.getDirection().getModZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isNaturalNetherEndContainer(top)) return;
        InventoryAction action = event.getAction();
        boolean clickedTop = event.getClickedInventory() == top;
        boolean inserting = clickedTop && (action == InventoryAction.PLACE_ALL || action == InventoryAction.PLACE_ONE
                || action == InventoryAction.PLACE_SOME || action == InventoryAction.HOTBAR_SWAP
                || action == InventoryAction.HOTBAR_MOVE_AND_READD || action == InventoryAction.SWAP_WITH_CURSOR);
        // Shift-click from the player's inventory moves items into the top container.
        boolean shiftInserting = !clickedTop && event.getClickedInventory() != null
                && action == InventoryAction.MOVE_TO_OTHER_INVENTORY;
        if (inserting || shiftInserting) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                player.sendMessage("네더와 엔드의 자연 생성 보관함에는 아이템을 넣을 수 없습니다.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isNaturalNetherEndContainer(top)) return;
        int topSize = top.getSize();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot >= 0 && rawSlot < topSize) {
                event.setCancelled(true);
                if (event.getWhoClicked() instanceof Player player) {
                    player.sendMessage("네더와 엔드의 자연 생성 보관함에는 아이템을 넣을 수 없습니다.");
                }
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (isNaturalNetherEndContainer(event.getDestination())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onImmortalCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().trim();
        if (command.startsWith("/")) command = command.substring(1);
        String[] parts = command.split("\\s+");
        if (parts.length < 2) return;
        String root = parts[0].toLowerCase(Locale.ROOT);
        if (root.contains(":")) root = root.substring(root.indexOf(':') + 1);
        String sub = parts[1].toLowerCase(Locale.ROOT);
        if (!(root.equals("immortal") || root.equals("im"))) return;
        if (!(sub.equals("enchant") || sub.equals("anvil"))) return;
        if (event.getPlayer().hasPermission("immortalenchant.admin")) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage("이 명령어는 관리자만 사용할 수 있습니다.");
    }

    private boolean isNaturalNetherEndContainer(Inventory inventory) {
        if (inventory == null) return false;
        InventoryHolder holder = inventory.getHolder();
        if (holder instanceof DoubleChest doubleChest) {
            return isNaturalNetherEndHolder(doubleChest.getLeftSide()) || isNaturalNetherEndHolder(doubleChest.getRightSide());
        }
        return isNaturalNetherEndHolder(holder);
    }

    private boolean isNaturalNetherEndHolder(InventoryHolder holder) {
        if (!(holder instanceof BlockState state) || !(state instanceof Container)) return false;
        World.Environment env = state.getWorld().getEnvironment();
        return env == World.Environment.NETHER || env == World.Environment.THE_END;
    }

    private boolean isInsideAnyContainerZone(World world, int x, int y, int z) {
        for (String value : playerContainers) {
            String[] p = value.split(";");
            if (p.length != 4) continue;
            if (!p[0].equals(world.getUID().toString())) continue;
            try {
                int cx = Integer.parseInt(p[1]);
                int cy = Integer.parseInt(p[2]);
                int cz = Integer.parseInt(p[3]);
                if (Math.abs(x - cx) <= CHEST_RADIUS && Math.abs(y - cy) <= CHEST_RADIUS && Math.abs(z - cz) <= CHEST_RADIUS) return true;
            } catch (NumberFormatException ignored) { }
        }
        return false;
    }

    private boolean pistonWouldEnterZone(List<Block> blocks, int dx, int dy, int dz) {
        for (Block block : blocks) {
            int x = block.getX() + dx;
            int y = block.getY() + dy;
            int z = block.getZ() + dz;
            if (isInsideAnyContainerZone(block.getWorld(), x, y, z)) return true;
        }
        return false;
    }

    private boolean isChestOrBarrel(Material type) {
        return type == Material.CHEST || type == Material.TRAPPED_CHEST || type == Material.BARREL;
    }

    private boolean isRestrictedWorkBlock(Material type) {
        return switch (type) {
            case FURNACE, BLAST_FURNACE, SMOKER, ANVIL, CHIPPED_ANVIL, DAMAGED_ANVIL,
                    HOPPER, DISPENSER, DROPPER, BREWING_STAND -> true;
            default -> false;
        };
    }

    private String key(Block block) {
        return block.getWorld().getUID() + ";" + block.getX() + ";" + block.getY() + ";" + block.getZ();
    }

    private void removeExplodedContainers(List<Block> blocks) {
        boolean changed = false;
        for (Block block : blocks) changed |= playerContainers.remove(key(block));
        if (changed) saveContainerData();
    }

    private void saveContainerData() {
        if (data == null || dataFile == null) return;
        data.set("containers", new ArrayList<>(playerContainers));
        try { data.save(dataFile); }
        catch (IOException ex) { getLogger().severe("Could not save placed container data: " + ex.getMessage()); }
    }

    private void deny(BlockPlaceEvent event, String message) {
        event.setCancelled(true);
        event.getPlayer().sendMessage(message);
    }
}
