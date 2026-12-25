package dev.emerald.enderlead;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class WorldGuardProtection {
    public static final String FLAG_NAME = "ender-lead";
    private static final String FLAG_CONFLICT_EXCEPTION =
            "com.sk89q.worldguard.protection.flags.registry.FlagConflictException";

    private static volatile Object enderLeadFlag;
    private static volatile ReflectionHandles handles;
    private static volatile boolean warnedFailure;

    private WorldGuardProtection() {
    }

    static final class ReflectionHandles {
        final Class<?> stateFlagClass;
        final Object emptyStateFlags;
        final Method wgGetInstance;
        final Method getPlatform;
        final Method getGlobalStateManager;
        final Method getWorldConfig;
        final Field useRegions;
        final Method getSessionManager;
        final Method hasBypass;
        final Method getRegionContainer;
        final Method createQuery;
        final Method getApplicableRegions;
        final Method queryState;
        final Method testBuild;
        final Method wgPluginInst;
        final Method wrapPlayer;
        final Method adaptWorld;
        final Method adaptLocation;

        ReflectionHandles(
                Class<?> stateFlagClass,
                Object emptyStateFlags,
                Method wgGetInstance,
                Method getPlatform,
                Method getGlobalStateManager,
                Method getWorldConfig,
                Field useRegions,
                Method getSessionManager,
                Method hasBypass,
                Method getRegionContainer,
                Method createQuery,
                Method getApplicableRegions,
                Method queryState,
                Method testBuild,
                Method wgPluginInst,
                Method wrapPlayer,
                Method adaptWorld,
                Method adaptLocation
        ) {
            this.stateFlagClass = stateFlagClass;
            this.emptyStateFlags = emptyStateFlags;
            this.wgGetInstance = wgGetInstance;
            this.getPlatform = getPlatform;
            this.getGlobalStateManager = getGlobalStateManager;
            this.getWorldConfig = getWorldConfig;
            this.useRegions = useRegions;
            this.getSessionManager = getSessionManager;
            this.hasBypass = hasBypass;
            this.getRegionContainer = getRegionContainer;
            this.createQuery = createQuery;
            this.getApplicableRegions = getApplicableRegions;
            this.queryState = queryState;
            this.testBuild = testBuild;
            this.wgPluginInst = wgPluginInst;
            this.wrapPlayer = wrapPlayer;
            this.adaptWorld = adaptWorld;
            this.adaptLocation = adaptLocation;
        }
    }

    public static void registerFlag(Logger logger) {
        Plugin wgPlugin = null;
        try {
            wgPlugin = Bukkit.getPluginManager().getPlugin("WorldGuard");
        } catch (Throwable ignored) {
        }
        ClassLoader classLoader = wgPlugin != null
                ? wgPlugin.getClass().getClassLoader()
                : WorldGuardProtection.class.getClassLoader();
        try {
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard", false, classLoader);
            Object wg = wgClass.getMethod("getInstance").invoke(null);
            if (wg == null) return;
            Object registry = wgClass.getMethod("getFlagRegistry").invoke(wg);
            if (registry == null) return;
            registerFlag(registry, classLoader, logger);
        } catch (ClassNotFoundException | NoClassDefFoundError ignored) {
        } catch (Throwable e) {
            if (logger != null) {
                logger.log(Level.WARNING, "[EnderLead] WorldGuard フラグ '" + FLAG_NAME + "' の登録に失敗しました。", e);
            }
        }
    }

    static void registerFlag(Object registry, ClassLoader classLoader, Logger logger) throws Exception {
        Class<?> registryClass = Class.forName(
                "com.sk89q.worldguard.protection.flags.registry.FlagRegistry", false, classLoader);
        Class<?> flagClass = Class.forName("com.sk89q.worldguard.protection.flags.Flag", false, classLoader);
        Class<?> stateFlagClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag", false, classLoader);
        Method getMethod = registryClass.getMethod("get", String.class);
        Object existing = getMethod.invoke(registry, FLAG_NAME);
        if (existing != null) {
            if (stateFlagClass.isInstance(existing)) {
                enderLeadFlag = existing;
                if (logger != null) {
                    logger.info("[EnderLead] 既存の WorldGuard フラグ '" + FLAG_NAME + "' を再利用します。");
                }
            } else {
                enderLeadFlag = null;
                if (logger != null) {
                    logger.warning("[EnderLead] WorldGuard フラグ '" + FLAG_NAME + "' が互換性のない型で登録済みのためスキップします。");
                }
            }
            return;
        }
        Object created = stateFlagClass
                .getConstructor(String.class, boolean.class)
                .newInstance(FLAG_NAME, false);
        Method registerMethod = registryClass.getMethod("register", flagClass);
        try {
            registerMethod.invoke(registry, created);
            enderLeadFlag = created;
            if (logger != null) {
                logger.info("[EnderLead] WorldGuard フラグ '" + FLAG_NAME + "' を登録しました。");
            }
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause != null && FLAG_CONFLICT_EXCEPTION.equals(cause.getClass().getName())) {
                Object afterConflict = getMethod.invoke(registry, FLAG_NAME);
                if (afterConflict != null && stateFlagClass.isInstance(afterConflict)) {
                    enderLeadFlag = afterConflict;
                    if (logger != null) {
                        logger.info("[EnderLead] 競合後の WorldGuard フラグ '" + FLAG_NAME + "' を再利用します。");
                    }
                } else {
                    enderLeadFlag = null;
                    if (logger != null) {
                        logger.warning("[EnderLead] WorldGuard フラグ '" + FLAG_NAME + "' の競合により登録をスキップしました。");
                    }
                }
            } else if (cause instanceof IllegalStateException) {
                enderLeadFlag = null;
                if (logger != null) {
                    logger.warning("[EnderLead] WorldGuard フラグ '" + FLAG_NAME + "' の登録にはサーバー再起動が必要です。");
                }
            } else {
                throw e;
            }
        }
    }

    public static boolean canUse(Player player, Location location) {
        if (player == null || location == null || location.getWorld() == null) return true;
        Plugin wgPlugin;
        try {
            PluginManager pm = Bukkit.getPluginManager();
            if (!pm.isPluginEnabled("WorldGuard")) return true;
            wgPlugin = pm.getPlugin("WorldGuard");
            if (wgPlugin == null) return true;
        } catch (Throwable ignored) {
            return true;
        }
        try {
            ReflectionHandles h = getOrLoadHandles(wgPlugin.getClass().getClassLoader());
            Object wg = h.wgGetInstance.invoke(null);
            if (wg == null) return true;
            Object platform = h.getPlatform.invoke(wg);
            if (platform == null) return true;
            Object weWorld = h.adaptWorld.invoke(null, location.getWorld());
            if (weWorld == null) return true;
            Object cfgManager = h.getGlobalStateManager.invoke(platform);
            if (cfgManager == null) return true;
            Object worldConfig = h.getWorldConfig.invoke(cfgManager, weWorld);
            if (worldConfig == null) return true;
            if (!h.useRegions.getBoolean(worldConfig)) return true;

            Object wgPluginInst = h.wgPluginInst.invoke(null);
            if (wgPluginInst == null) return true;
            Object localPlayer = h.wrapPlayer.invoke(wgPluginInst, player);
            if (localPlayer == null) return true;
            Object sessionManager = h.getSessionManager.invoke(platform);
            if (sessionManager == null) return true;
            if (Boolean.TRUE.equals(h.hasBypass.invoke(sessionManager, localPlayer, weWorld))) return true;

            Object container = h.getRegionContainer.invoke(platform);
            if (container == null) return true;
            Object query = h.createQuery.invoke(container);
            if (query == null) return true;
            Object weLoc = h.adaptLocation.invoke(null, location);
            if (weLoc == null) return true;

            Object currentFlag = enderLeadFlag;
            if (currentFlag != null && h.stateFlagClass.isInstance(currentFlag)) {
                Object regions = h.getApplicableRegions.invoke(query, weLoc);
                if (regions == null) return true;
                Object flagArr = Array.newInstance(h.stateFlagClass, 1);
                Array.set(flagArr, 0, currentFlag);
                Object state = h.queryState.invoke(regions, localPlayer, flagArr);
                if (state != null) {
                    return resolveDecision(state, () -> false);
                }
            }
            boolean buildAllowed = Boolean.TRUE.equals(
                    h.testBuild.invoke(query, weLoc, localPlayer, h.emptyStateFlags));
            return resolveDecision(null, () -> buildAllowed);
        } catch (Throwable e) {
            if (!warnedFailure) {
                warnedFailure = true;
                Bukkit.getLogger().log(Level.WARNING, "[EnderLead] WorldGuard 保護判定に失敗したため許可扱いにします。", e);
            }
            return true;
        }
    }

    static boolean resolveDecision(Object flagState, BooleanSupplier buildFallback) {
        if (flagState != null) {
            return "ALLOW".equals(flagState.toString());
        }
        return buildFallback.getAsBoolean();
    }

    static ReflectionHandles loadHandles(ClassLoader classLoader) throws Exception {
        Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard", false, classLoader);
        Class<?> platformClass = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform", false, classLoader);
        Class<?> cfgManagerClass = Class.forName("com.sk89q.worldguard.config.ConfigurationManager", false, classLoader);
        Class<?> worldCfgClass = Class.forName("com.sk89q.worldguard.config.WorldConfiguration", false, classLoader);
        Class<?> sessionManagerClass = Class.forName("com.sk89q.worldguard.session.SessionManager", false, classLoader);
        Class<?> regionContainerClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer", false, classLoader);
        Class<?> regionQueryClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionQuery", false, classLoader);
        Class<?> regionSetClass = Class.forName("com.sk89q.worldguard.protection.ApplicableRegionSet", false, classLoader);
        Class<?> localPlayerClass = Class.forName("com.sk89q.worldguard.LocalPlayer", false, classLoader);
        Class<?> associableClass = Class.forName("com.sk89q.worldguard.protection.association.RegionAssociable", false, classLoader);
        Class<?> stateFlagClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag", false, classLoader);
        Class<?> wgPluginClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin", false, classLoader);
        Class<?> bukkitAdapterClass = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", false, classLoader);
        Class<?> weWorldClass = Class.forName("com.sk89q.worldedit.world.World", false, classLoader);
        Class<?> weLocationClass = Class.forName("com.sk89q.worldedit.util.Location", false, classLoader);
        Object emptyStateFlags = Array.newInstance(stateFlagClass, 0);
        Class<?> stateFlagArrayClass = emptyStateFlags.getClass();

        return new ReflectionHandles(
                stateFlagClass,
                emptyStateFlags,
                wgClass.getMethod("getInstance"),
                wgClass.getMethod("getPlatform"),
                platformClass.getMethod("getGlobalStateManager"),
                cfgManagerClass.getMethod("get", weWorldClass),
                worldCfgClass.getField("useRegions"),
                platformClass.getMethod("getSessionManager"),
                sessionManagerClass.getMethod("hasBypass", localPlayerClass, weWorldClass),
                platformClass.getMethod("getRegionContainer"),
                regionContainerClass.getMethod("createQuery"),
                regionQueryClass.getMethod("getApplicableRegions", weLocationClass),
                regionSetClass.getMethod("queryState", associableClass, stateFlagArrayClass),
                regionQueryClass.getMethod("testBuild", weLocationClass, localPlayerClass, stateFlagArrayClass),
                wgPluginClass.getMethod("inst"),
                wgPluginClass.getMethod("wrapPlayer", Player.class),
                bukkitAdapterClass.getMethod("adapt", World.class),
                bukkitAdapterClass.getMethod("adapt", Location.class)
        );
    }

    private static ReflectionHandles getOrLoadHandles(ClassLoader classLoader) throws Exception {
        ReflectionHandles current = handles;
        if (current != null) return current;
        ReflectionHandles loaded = loadHandles(classLoader);
        handles = loaded;
        return loaded;
    }

    static void resetForTest() {
        enderLeadFlag = null;
        handles = null;
        warnedFailure = false;
    }

    static Object getRegisteredFlagForTest() {
        return enderLeadFlag;
    }
}
