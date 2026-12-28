package kr.mobmorph;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * OP 전용 몹 변신 플러그인
 * /변신 <몹 이름>  : 그 몹으로 변신 (한글 또는 영어 이름)
 * /변신 해제       : 원래대로
 * /변신 목록       : 쓸 수 있는 이름 보기
 *
 * 원리: 내 몸을 다른 사람들에게 숨기고, 같은 자리에 AI 없는 몹을 계속 따라다니게 함.
 */
public class MobMorph extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String PREFIX = "§d[변신] §f";

    /** 플레이어 → 변신 몹 */
    private final Map<UUID, LivingEntity> morphs = new HashMap<>();
    /** 변신 몹 → 플레이어 */
    private final Map<UUID, UUID> mobOwner = new HashMap<>();
    /** 한글 이름 → 영어 이름 */
    private final Map<String, String> koNames = new LinkedHashMap<>();
    private NamespacedKey tagKey;

    @Override
    public void onEnable() {
        tagKey = new NamespacedKey(this, "morph_mob");
        fillKoreanNames();

        Bukkit.getPluginManager().registerEvents(this, this);
        getCommand("변신").setExecutor(this);
        getCommand("변신").setTabCompleter(this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1L, 1L);

        // 서버가 꺼질 때 남은 변신 몹 청소
        Bukkit.getWorlds().forEach(w -> w.getLivingEntities().forEach(this::removeIfOrphan));
        getLogger().info("MobMorph 켜짐: OP 전용 /변신");
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(morphs.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                unmorph(p);
            } else {
                LivingEntity mob = morphs.remove(id);
                if (mob != null) {
                    mobOwner.remove(mob.getUniqueId());
                    mob.remove();
                }
            }
        }
    }

    private void fillKoreanNames() {
        String[][] pairs = {
                {"좀비", "zombie"}, {"크리퍼", "creeper"}, {"스켈레톤", "skeleton"}, {"거미", "spider"},
                {"동굴거미", "cave_spider"}, {"엔더맨", "enderman"}, {"마녀", "witch"}, {"슬라임", "slime"},
                {"마그마큐브", "magma_cube"}, {"블레이즈", "blaze"}, {"가스트", "ghast"}, {"위더", "wither"},
                {"위더스켈레톤", "wither_skeleton"}, {"엔더드래곤", "ender_dragon"}, {"피글린", "piglin"},
                {"좀비피글린", "zombified_piglin"}, {"허스크", "husk"}, {"드라운드", "drowned"},
                {"팬텀", "phantom"}, {"필리저", "pillager"}, {"소환사", "evoker"}, {"방랑상인", "wandering_trader"},
                {"마을주민", "villager"}, {"철골렘", "iron_golem"}, {"눈골렘", "snow_golem"}, {"소", "cow"},
                {"돼지", "pig"}, {"양", "sheep"}, {"닭", "chicken"}, {"말", "horse"}, {"당나귀", "donkey"},
                {"라마", "llama"}, {"늑대", "wolf"}, {"고양이", "cat"}, {"오셀롯", "ocelot"}, {"여우", "fox"},
                {"토끼", "rabbit"}, {"앵무새", "parrot"}, {"박쥐", "bat"}, {"꿀벌", "bee"}, {"거북이", "turtle"},
                {"판다", "panda"}, {"북극곰", "polar_bear"}, {"오징어", "squid"}, {"돌고래", "dolphin"},
                {"아홀로틀", "axolotl"}, {"염소", "goat"}, {"개구리", "frog"}, {"낙타", "camel"},
                {"스니퍼", "sniffer"}, {"워든", "warden"}, {"호글린", "hoglin"}, {"스트라이더", "strider"},
                {"좀벌레", "silverfish"}, {"엔더마이트", "endermite"}, {"수호자", "guardian"},
                {"셜커", "shulker"}, {"버섯소", "mooshroom"}, {"아르마딜로", "armadillo"}, {"브리즈", "breeze"}
        };
        for (String[] p : pairs) koNames.put(p[0], p[1]);
    }

    // =====================================================================
    // 이름 찾기
    // =====================================================================
    private boolean isAllowed(EntityType t) {
        return t != null && t.isAlive() && t.isSpawnable() && !t.getKey().getKey().equals("player");
    }

    private EntityType findType(String input) {
        String key = koNames.getOrDefault(input, input).toLowerCase(Locale.ROOT).replace(' ', '_');
        NamespacedKey nk = NamespacedKey.fromString("minecraft:" + key);
        if (nk == null) return null;
        EntityType t = Registry.ENTITY_TYPE.get(nk);
        return isAllowed(t) ? t : null;
    }

    // =====================================================================
    // 명령어
    // =====================================================================
    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("플레이어만 사용할 수 있어요.");
            return true;
        }
        if (!p.isOp()) {
            p.sendMessage(PREFIX + "§cOP만 쓸 수 있어요.");
            return true;
        }
        if (args.length == 0) {
            p.sendMessage(PREFIX + "사용법");
            p.sendMessage("§7/변신 <몹 이름> §f- 그 몹으로 변신 (예: /변신 좀비, /변신 cow)");
            p.sendMessage("§7/변신 해제 §f- 원래대로");
            p.sendMessage("§7/변신 목록 §f- 쓸 수 있는 한글 이름 보기");
            return true;
        }

        String arg = args[0];
        if (arg.equals("해제") || arg.equalsIgnoreCase("off")) {
            if (unmorph(p)) {
                p.sendMessage(PREFIX + "원래 모습으로 돌아왔어요.");
            } else {
                p.sendMessage(PREFIX + "§c변신 중이 아니에요.");
            }
            return true;
        }
        if (arg.equals("목록") || arg.equalsIgnoreCase("list")) {
            p.sendMessage(PREFIX + "한글 이름: §7" + String.join(", ", koNames.keySet()));
            p.sendMessage("§8영어 이름(zombie, cow 등)도 돼요. 입력하다가 Tab 키를 누르면 자동으로 나와요.");
            return true;
        }

        EntityType type = findType(arg);
        if (type == null) {
            p.sendMessage(PREFIX + "§c그런 몹은 없어요. /변신 목록 으로 이름을 확인해 보세요.");
            return true;
        }
        morph(p, type, arg);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] args) {
        List<String> out = new ArrayList<>();
        if (!s.isOp() || args.length != 1) return out;

        out.add("해제");
        out.add("목록");
        out.addAll(koNames.keySet());
        for (EntityType t : Registry.ENTITY_TYPE) {
            if (isAllowed(t)) out.add(t.getKey().getKey());
        }
        String last = args[0].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }

    // =====================================================================
    // 변신 / 해제
    // =====================================================================
    private void morph(Player p, EntityType type, String shownName) {
        unmorph(p); // 이미 변신 중이면 먼저 해제

        Entity spawned;
        try {
            spawned = p.getWorld().spawnEntity(p.getLocation(), type);
        } catch (RuntimeException ex) {
            p.sendMessage(PREFIX + "§c그 몹으로는 변신할 수 없어요.");
            getLogger().warning("변신 몹 소환 실패(" + type.getKey() + "): " + ex);
            return;
        }
        if (!(spawned instanceof LivingEntity mob) || !mob.isValid()) {
            spawned.remove();
            p.sendMessage(PREFIX + "§c그 몹으로는 변신할 수 없어요.");
            return;
        }

        mob.setAI(false);
        mob.setSilent(true);
        mob.setCollidable(false);
        mob.setGravity(false);
        mob.setPersistent(false);
        mob.getPersistentDataContainer().set(tagKey, PersistentDataType.BYTE, (byte) 1);

        // 나는 몹이 안 보이고, 다른 사람들은 내 몸이 안 보임
        p.hideEntity(this, mob);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(p)) other.hideEntity(this, p);
        }

        morphs.put(p.getUniqueId(), mob);
        mobOwner.put(mob.getUniqueId(), p.getUniqueId());
        p.sendMessage(PREFIX + "§a" + shownName + "(으)로 변신했어요! §7(/변신 해제 로 돌아와요)");
    }

    /** 변신을 풀고 true 반환. 변신 중이 아니었으면 false */
    private boolean unmorph(Player p) {
        LivingEntity mob = morphs.remove(p.getUniqueId());
        if (mob == null) return false;

        mobOwner.remove(mob.getUniqueId());
        mob.remove();
        for (Player other : Bukkit.getOnlinePlayers()) {
            other.showEntity(this, p);
        }
        return true;
    }

    /** 몹을 매 틱마다 내 위치로 옮김 */
    private void tick() {
        Iterator<Map.Entry<UUID, LivingEntity>> it = morphs.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, LivingEntity> e = it.next();
            Player p = Bukkit.getPlayer(e.getKey());
            LivingEntity mob = e.getValue();

            if (p == null || !p.isOnline() || p.isDead() || !mob.isValid()) {
                it.remove();
                mobOwner.remove(mob.getUniqueId());
                mob.remove();
                if (p != null && p.isOnline()) {
                    for (Player other : Bukkit.getOnlinePlayers()) other.showEntity(this, p);
                    if (!p.isDead()) p.sendMessage(PREFIX + "변신이 풀렸어요.");
                }
                continue;
            }

            Location loc = p.getLocation();
            mob.teleport(loc);
            mob.setRotation(loc.getYaw(), loc.getPitch());
        }
    }

    private void removeIfOrphan(Entity en) {
        if (en.getPersistentDataContainer().has(tagKey, PersistentDataType.BYTE)
                && !mobOwner.containsKey(en.getUniqueId())) {
            en.remove();
        }
    }

    // =====================================================================
    // 이벤트
    // =====================================================================
    /** 변신 몹을 때리면 몹은 안 죽고, 그 피해가 변신한 사람에게 전달됨 */
    @EventHandler(ignoreCancelled = true)
    public void onMobDamage(EntityDamageEvent e) {
        UUID ownerId = mobOwner.get(e.getEntity().getUniqueId());
        if (ownerId == null) return;

        e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent byEntity) {
            Player owner = Bukkit.getPlayer(ownerId);
            if (owner != null && !byEntity.getDamager().equals(owner)) {
                owner.damage(byEntity.getDamage(), byEntity.getDamager());
            }
        }
    }

    /** 다른 몹이 변신 몹을 노리지 않게 */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() != null && mobOwner.containsKey(e.getTarget().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    /** 변신 몹과 상호작용(거래, 안장 등) 못 하게 */
    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (mobOwner.containsKey(e.getRightClicked().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    /** 새로 들어온 사람에게도 변신 중인 사람의 몸이 안 보이게 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player joiner = e.getPlayer();
        for (UUID id : morphs.keySet()) {
            Player morphed = Bukkit.getPlayer(id);
            if (morphed != null && !morphed.equals(joiner)) joiner.hideEntity(this, morphed);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        unmorph(e.getPlayer());
    }

    /** 혹시 남은 변신 몹이 불러와지면 지움 */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) removeIfOrphan(en);
    }
}
