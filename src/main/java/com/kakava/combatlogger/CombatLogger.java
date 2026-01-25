package com.kakava.combatlogger;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public class CombatLogger extends JavaPlugin implements Listener {

    private Map<UUID, Long> combatPlayers = new HashMap<>();
    private FileConfiguration config;
    private boolean worldGuardEnabled = false;

    // Настройки из конфига
    private int combatTime;
    private boolean dropItems;
    private boolean broadcastMessage;
    private boolean playSound;
    private List<String> blockedCommands;
    private boolean clearInventory;
    private boolean blockCommands;
    private boolean respectWorldGuard;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfig();

        Bukkit.getPluginManager().registerEvents(this, this);
        startCombatTimer();

        checkWorldGuard();
        getLogger().info(
            "CombatLogger включен! Время боя: " + combatTime + " сек."
        );

        if (worldGuardEnabled) {
            getLogger().info("WorldGuard интеграция активна");
        }
    }

    private void checkWorldGuard() {
        try {
            if (
                getServer().getPluginManager().getPlugin("WorldGuard") != null
            ) {
                worldGuardEnabled = true;
                getLogger().info("WorldGuard обнаружен, интеграция включена");
            } else {
                worldGuardEnabled = false;
                getLogger().info(
                    "WorldGuard не найден, PvP будет работать везде"
                );
            }
        } catch (Exception e) {
            worldGuardEnabled = false;
            getLogger().warning(
                "Ошибка при проверке WorldGuard: " + e.getMessage()
            );
        }
    }

    private void loadConfig() {
        config = getConfig();

        combatTime = config.getInt("combat.time", 15);
        dropItems = config.getBoolean("punishments.drop-items", true);
        broadcastMessage = config.getBoolean("punishments.broadcast", true);
        playSound = config.getBoolean("punishments.play-sound", true);
        clearInventory = config.getBoolean(
            "punishments.clear-inventory",
            false
        );
        blockCommands = config.getBoolean("block-commands.enabled", true);
        blockedCommands = config.getStringList("blocked-commands");
        respectWorldGuard = config.getBoolean(
            "worldguard.respect-regions",
            true
        );

        // Пример команд по умолчанию
        if (blockedCommands.isEmpty()) {
            blockedCommands = Arrays.asList(
                "home",
                "spawn",
                "tpa",
                "warp",
                "back"
            );
            config.set("blocked-commands", blockedCommands);
            saveConfig();
        }

        if (!config.contains("worldguard.respect-regions")) {
            config.set("worldguard.respect-regions", respectWorldGuard);
            saveConfig();
        }
    }

    private boolean isInSafeZone(Player player) {
        if (!worldGuardEnabled || !respectWorldGuard) {
            return false; // Без WorldGuard нет безопасных зон
        }

        try {
            RegionQuery query = WorldGuard.getInstance()
                .getPlatform()
                .getRegionContainer()
                .createQuery();
            ApplicableRegionSet regions = query.getApplicableRegions(
                BukkitAdapter.adapt(player.getLocation())
            );

            // Логируем для отладки
            getLogger().info(
                "Проверка регионов для " +
                    player.getName() +
                    " в " +
                    player.getLocation() +
                    ", количество регионов: " +
                    regions.size()
            );

            // Проверяем каждый регион отдельно
            for (com.sk89q.worldguard.protection.regions.ProtectedRegion region : regions) {
                getLogger().info("Регион: " + region.getId());
            }

            // Правильная проверка флага PVP
            // Второй параметр - это GlobalRegionMembers (null для проверки глобально)
            // Третий параметр - это LocalRegionMembers (null для проверки глобально)
            StateFlag.State pvpState = regions.queryState(
                null,
                null,
                Flags.PVP
            );

            getLogger().info(
                "PvP состояние для " + player.getName() + ": " + pvpState
            );

            // Если PvP запрещён в регионе
            if (pvpState == StateFlag.State.DENY) {
                getLogger().info(
                    player.getName() +
                        " находится в безопасной зоне (PvP запрещён)"
                );
                return true;
            }

            // Если PvP разрешён или не установлен (ALLOW или null)
            return false;
        } catch (Exception e) {
            getLogger().warning(
                "Ошибка при проверке WorldGuard регионов для " +
                    player.getName() +
                    ": " +
                    e.getMessage()
            );
            e.printStackTrace();
            return false;
        }
    }

    @EventHandler
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        if (!(event.getDamager() instanceof Player)) return;

        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();

        // Проверка на самоповреждение
        if (victim.equals(attacker)) return;

        // Проверка на байпас
        if (
            victim.hasPermission("combatlogger.bypass") ||
            attacker.hasPermission("combatlogger.bypass")
        ) return;

        if (worldGuardEnabled && respectWorldGuard) {
            boolean victimInSafeZone = isInSafeZone(victim);
            boolean attackerInSafeZone = isInSafeZone(attacker);

            getLogger().info(
                "Проверка PvP: " +
                    attacker.getName() +
                    " -> " +
                    victim.getName()
            );
            getLogger().info(
                "В безопасной зоне: атакующий=" +
                    attackerInSafeZone +
                    ", жертва=" +
                    victimInSafeZone
            );

            // Если хотя бы один игрок в безопасной зоне
            if (victimInSafeZone || attackerInSafeZone) {
                event.setCancelled(true);

                if (victimInSafeZone && !attackerInSafeZone) {
                    attacker.sendMessage(
                        ChatColor.RED +
                            "Этот игрок находится в безопасной зоне!"
                    );
                    victim.sendMessage(
                        ChatColor.YELLOW +
                            attacker.getName() +
                            " попытался атаковать вас в безопасной зоне"
                    );
                    getLogger().info(
                        "Атака отменена: жертва в безопасной зоне"
                    );
                } else if (!victimInSafeZone && attackerInSafeZone) {
                    attacker.sendMessage(
                        ChatColor.RED + "Вы находитесь в безопасной зоне!"
                    );
                    getLogger().info(
                        "Атака отменена: атакующий в безопасной зоне"
                    );
                } else {
                    attacker.sendMessage(
                        ChatColor.RED +
                            "Оба игрока находятся в безопасной зоне!"
                    );
                    getLogger().info("Атака отменена: оба в безопасной зоне");
                }

                if (playSound) {
                    attacker.playSound(
                        attacker.getLocation(),
                        Sound.BLOCK_NOTE_BLOCK_BASS,
                        1.0f,
                        0.5f
                    );
                }

                return;
            }
        }

        // Добавляем обоих в комбат
        tagPlayer(victim);
        tagPlayer(attacker);

        // Уведомление
        sendActionBar(
            victim,
            "§cВы в бою! Не выходите " + combatTime + " сек."
        );
        sendActionBar(attacker, "§cВы атаковали игрока!");

        getLogger().info(
            "Игроки добавлены в комбат: " +
                attacker.getName() +
                " и " +
                victim.getName()
        );
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        Player player = event.getEntity();

        // Если игрок умер от нашего плагина, отменяем стандартный дроп
        if (player.hasMetadata("combatlogger_death")) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            player.removeMetadata("combatlogger_death", this);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!blockCommands) return;

        Player player = event.getPlayer();

        // Проверка на байпас
        if (player.hasPermission("combatlogger.bypass.commands")) {
            return;
        }

        // Проверяем, находится ли игрок в бою
        if (!isInCombat(player)) {
            return;
        }

        // Получаем команду (убираем "/" в начале)
        String message = event.getMessage();
        if (message.startsWith("/")) {
            message = message.substring(1);
        }

        // Получаем первую часть команды (без аргументов)
        String command = message.split(" ")[0].toLowerCase();

        // Проверяем, заблокирована ли команда
        boolean isBlocked = false;
        for (String blocked : blockedCommands) {
            if (blocked.startsWith("/")) {
                blocked = blocked.substring(1);
            }

            // Простая проверка на совпадение
            if (command.equalsIgnoreCase(blocked)) {
                isBlocked = true;
                break;
            }

            // Проверка с использованием * для подкоманд
            if (blocked.contains("*")) {
                String pattern = blocked.replace("*", ".*");
                if (command.matches(pattern)) {
                    isBlocked = true;
                    break;
                }
            }

            // Проверка на алиасы (например, "home" блокирует "homes" и "home:")
            if (
                command.startsWith(blocked.toLowerCase() + ":") ||
                command.startsWith(blocked.toLowerCase())
            ) {
                isBlocked = true;
                break;
            }
        }

        // Если команда заблокирована
        if (isBlocked) {
            event.setCancelled(true);

            // Отправляем сообщение об ошибке
            String errorMessage = config.getString("messages.command-blocked");
            if (errorMessage == null || errorMessage.isEmpty()) {
                errorMessage =
                    "&cВы не можете использовать эту команду во время боя!";
            }

            long taggedTime = combatPlayers.get(player.getUniqueId());
            long currentTime = System.currentTimeMillis();
            long elapsedSeconds = (currentTime - taggedTime) / 1000;
            long remaining = combatTime - elapsedSeconds;

            errorMessage = errorMessage
                .replace("%player%", player.getName())
                .replace("%time%", String.valueOf(remaining))
                .replace("%command%", command);

            player.sendMessage(
                ChatColor.translateAlternateColorCodes('&', errorMessage)
            );

            // Также можно отправить в action bar
            sendActionBar(
                player,
                "§cКоманда заблокирована! Осталось: §4" + remaining + "§c сек."
            );
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        // Если игрок в комбате
        if (isInCombat(player)) {
            punishCombatLogger(player);
        }
    }

    private void punishCombatLogger(Player player) {
        // Помечаем игрока, чтобы предотвратить стандартный дроп при смерти
        player.setMetadata(
            "combatlogger_death",
            new org.bukkit.metadata.FixedMetadataValue(this, true)
        );

        // 1. Эффекты
        if (playSound) {
            player
                .getWorld()
                .playSound(
                    player.getLocation(),
                    Sound.ENTITY_LIGHTNING_BOLT_THUNDER,
                    1.0f,
                    1.0f
                );
        }

        // 2. Выброс инвентаря
        if (dropItems) {
            // Получаем и сохраняем все предметы ДО очистки
            List<ItemStack> allItems = new ArrayList<>();

            // Основной инвентарь (слоты 0-35)
            ItemStack[] contents = player.getInventory().getContents();
            for (int i = 0; i < contents.length; i++) {
                ItemStack item = contents[i];
                if (item != null && !item.getType().isAir()) {
                    allItems.add(item.clone()); // Клонируем, чтобы не потерять
                }
            }

            // Броня (слоты 36-39)
            ItemStack[] armorContents = player
                .getInventory()
                .getArmorContents();
            for (ItemStack armor : armorContents) {
                if (armor != null && !armor.getType().isAir()) {
                    allItems.add(armor.clone());
                }
            }

            // Оффхенд (слот 40, для версий 1.9+)
            try {
                ItemStack offhand = player.getInventory().getItemInOffHand();
                if (offhand != null && !offhand.getType().isAir()) {
                    allItems.add(offhand.clone());
                }
            } catch (NoSuchMethodError e) {
                // Для старых версий
            }

            // 3. Очистка инвентаря (делаем это перед дропом)
            player.getInventory().clear();
            player.getInventory().setArmorContents(new ItemStack[4]);

            // Очищаем оффхенд
            try {
                player.getInventory().setItemInOffHand(null);
            } catch (NoSuchMethodError e) {
                // Для старых версий
            }

            // Сбрасываем уровень опыта и сохраняем его для дропа
            int exp = player.getTotalExperience();
            player.setTotalExperience(0);
            player.setLevel(0);
            player.setExp(0);

            // 4. Дропаем ВСЕ предметы
            for (ItemStack item : allItems) {
                if (item != null && !item.getType().isAir()) {
                    player
                        .getWorld()
                        .dropItemNaturally(player.getLocation(), item);
                }
            }

            // 5. Дроп опыта
            if (exp > 0) {
                player
                    .getWorld()
                    .spawn(
                        player.getLocation(),
                        org.bukkit.entity.ExperienceOrb.class
                    )
                    .setExperience(exp);
            }
        } else if (clearInventory) {
            // Если не дропаем, но нужно очистить
            player.getInventory().clear();
            player.getInventory().setArmorContents(new ItemStack[4]);
            try {
                player.getInventory().setItemInOffHand(null);
            } catch (NoSuchMethodError e) {
                // Для старых версий
            }
            player.setTotalExperience(0);
            player.setLevel(0);
            player.setExp(0);
        }

        // 6. Убийство игрока (после дропа предметов)
        player.setHealth(0.0);

        // 7. Сообщение в чат
        if (broadcastMessage) {
            String message = config.getString("messages.broadcast-escape");

            if (message == null || message.isEmpty()) {
                message = "&cИгрок %player% вышел во время боя и был наказан!";
            }

            message = message
                .replace("%player%", player.getName())
                .replace("%time%", String.valueOf(combatTime));

            Bukkit.broadcastMessage(
                ChatColor.translateAlternateColorCodes('&', message)
            );
        }

        // 8. Логирование
        getLogger().warning(
            "Игрок " + player.getName() + " наказан за комбат-лог!"
        );

        // Удаляем из комбата
        combatPlayers.remove(player.getUniqueId());

        // Удаляем метаданные через тик, чтобы избежать утечек памяти
        Bukkit.getScheduler().runTaskLater(
            this,
            () -> {
                if (player.isOnline()) {
                    player.removeMetadata("combatlogger_death", this);
                }
            },
            20L
        );
    }

    private void tagPlayer(Player player) {
        long currentTime = System.currentTimeMillis();

        // Проверяем, не тегнут ли уже игрок
        if (combatPlayers.containsKey(player.getUniqueId())) {
            long taggedTime = combatPlayers.get(player.getUniqueId());
            long elapsedSeconds = (currentTime - taggedTime) / 1000;

            // Если уже в комбате, просто обновляем время
            if (elapsedSeconds < combatTime) {
                combatPlayers.put(player.getUniqueId(), currentTime);
                return;
            }
        }

        combatPlayers.put(player.getUniqueId(), currentTime);

        // Отправляем сообщение
        String message = config.getString("messages.combat-tagged");
        if (message == null || message.isEmpty()) {
            message = "&cВы в бою! Не выходите %time% секунд!";
        }

        message = message
            .replace("%player%", player.getName())
            .replace("%time%", String.valueOf(combatTime));

        player.sendMessage(
            ChatColor.translateAlternateColorCodes('&', message)
        );
    }

    private boolean isInCombat(Player player) {
        if (!combatPlayers.containsKey(player.getUniqueId())) return false;

        long taggedTime = combatPlayers.get(player.getUniqueId());
        long currentTime = System.currentTimeMillis();
        long elapsedSeconds = (currentTime - taggedTime) / 1000;

        return elapsedSeconds < combatTime;
    }

    private void startCombatTimer() {
        Bukkit.getScheduler().runTaskTimer(
            this,
            () -> {
                Iterator<Map.Entry<UUID, Long>> iterator = combatPlayers
                    .entrySet()
                    .iterator();

                while (iterator.hasNext()) {
                    Map.Entry<UUID, Long> entry = iterator.next();
                    Player player = Bukkit.getPlayer(entry.getKey());

                    if (player == null || !player.isOnline()) {
                        iterator.remove();
                        continue;
                    }

                    long taggedTime = entry.getValue();
                    long currentTime = System.currentTimeMillis();
                    long elapsedSeconds = (currentTime - taggedTime) / 1000;
                    long remaining = combatTime - elapsedSeconds;

                    if (remaining <= 0) {
                        // Комбат окончен
                        iterator.remove();
                        player.sendMessage(
                            ChatColor.GREEN + "Вы вышли из режима боя!"
                        );
                    } else {
                        sendActionBar(
                            player,
                            "§cБой окончится через §4" + remaining + "§c сек!"
                        );
                    }
                }
            },
            20L,
            20L
        ); // Каждую секунду
    }

    private void sendActionBar(Player player, String message) {
        try {
            // Поддержка ActionBar для разных версий
            player
                .spigot()
                .sendMessage(
                    net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(
                        message
                    )
                );
        } catch (Exception e) {
            player.sendMessage(message);
        }
    }

    @Override
    public boolean onCommand(
        CommandSender sender,
        Command cmd,
        String label,
        String[] args
    ) {
        if (args.length == 0) {
            sender.sendMessage("§eКоманды CombatLogger:");
            sender.sendMessage(
                "§6/combatlogger reload §7- Перезагрузить конфиг"
            );
            sender.sendMessage(
                "§6/combatlogger tag <игрок> §7- Принудительно затегерить"
            );
            sender.sendMessage(
                "§6/combatlogger untag <игрок> §7- Снять тег комбата"
            );
            sender.sendMessage(
                "§6/combatlogger status <игрок> §7- Проверить статус"
            );
            sender.sendMessage(
                "§6/combatlogger blocked §7- Показать заблокированные команды"
            );
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload":
                reloadConfig();
                loadConfig();
                sender.sendMessage("§aКонфиг перезагружен!");
                break;
            case "tag":
                if (args.length < 2) {
                    sender.sendMessage(
                        "§cИспользование: /combatlogger tag <игрок>"
                    );
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    sender.sendMessage("§cИгрок не найден!");
                    return true;
                }
                tagPlayer(target);
                sender.sendMessage(
                    "§aИгрок " + target.getName() + " теперь в комбате!"
                );
                break;
            case "untag":
                if (args.length < 2) {
                    sender.sendMessage(
                        "§cИспользование: /combatlogger untag <игрок>"
                    );
                    return true;
                }
                Player target2 = Bukkit.getPlayer(args[1]);
                if (target2 == null) {
                    sender.sendMessage("§cИгрок не найден!");
                    return true;
                }
                combatPlayers.remove(target2.getUniqueId());
                sender.sendMessage(
                    "§aС игрока " + target2.getName() + " снят тег комбата!"
                );
                break;
            case "status":
                Player target3 =
                    args.length > 1
                        ? Bukkit.getPlayer(args[1])
                        : (sender instanceof Player ? (Player) sender : null);
                if (target3 == null) {
                    sender.sendMessage("§cИгрок не найден!");
                    return true;
                }
                boolean inCombat = isInCombat(target3);
                long remainingTime = 0;
                if (inCombat) {
                    long taggedTime = combatPlayers.get(target3.getUniqueId());
                    long currentTime = System.currentTimeMillis();
                    long elapsedSeconds = (currentTime - taggedTime) / 1000;
                    remainingTime = combatTime - elapsedSeconds;
                }
                sender.sendMessage(
                    "§eИгрок §6" +
                        target3.getName() +
                        (inCombat
                            ? " §cв комбате! Осталось: §4" +
                              remainingTime +
                              "§c сек."
                            : " §aне в комбате")
                );
                break;
            case "blocked":
            case "commands":
                sender.sendMessage("§eЗаблокированные команды в бою:");
                for (String blockedCmd : blockedCommands) {
                    sender.sendMessage("§7- §6" + blockedCmd);
                }
                sender.sendMessage(
                    "§eВсего: §6" + blockedCommands.size() + "§e команд"
                );
                break;
            default:
                sender.sendMessage("§cНеизвестная команда!");
        }

        return true;
    }
}
