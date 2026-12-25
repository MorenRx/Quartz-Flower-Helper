package top.morenrx.quartz_flower_helper.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import top.morenrx.quartz_flower_helper.controller.AutoRollManager;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class AutoRollConfig {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final double DEFAULT_MIN_ATTR_PERCENT = 1.0;
    private static final double DEFAULT_MAX_ATTR_PERCENT = 16.0;
    private static final int SAVE_DEBOUNCE_TICKS = 10;

    public Set<String> selectedAttributes = new HashSet<>();
    public Set<String> selectedProvideEffects = new HashSet<>();
    public Set<String> selectedImmuneEffects = new HashSet<>();
    public double minAttrPercent = DEFAULT_MIN_ATTR_PERCENT;
    public double maxAttrPercent = DEFAULT_MAX_ATTR_PERCENT;
    public Set<String> selectedMods = new HashSet<>();
    public int provideEffectFilterType = 0;
    public int immuneEffectFilterType = 0;
    public Set<String> favoriteAttributes = new HashSet<>();
    public Set<String> favoriteProvideEffects = new HashSet<>();
    public Set<String> favoriteImmuneEffects = new HashSet<>();
    public boolean showHelp = true;
    public int rollIntervalTicks = 0;

    private static AutoRollConfig INSTANCE = null;
    private static boolean savePending = false;
    private static int saveCountdown = 0;

    private static Path getConfigPath() {
        return FMLPaths.CONFIGDIR.get().resolve("quartz_flower_helper.json");
    }

    public static AutoRollConfig getInstance() {
        if (INSTANCE == null) load();
        return INSTANCE;
    }

    public static synchronized void load() {
        if (INSTANCE == null) INSTANCE = new AutoRollConfig();

        Path configPath = getConfigPath();
        if (Files.exists(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                AutoRollConfig loaded = GSON.fromJson(reader, AutoRollConfig.class);
                if (loaded != null) {
                    loaded.normalize();
                    INSTANCE = loaded;
                    savePending = false;
                    saveCountdown = 0;
                    applyToCriteria();
                    return;
                }
            } catch (Exception e) {
                LOGGER.error("魔法石英花助手配置加载失败，将使用默认配置!", e);
            }
        }

        INSTANCE.normalize();
        savePending = false;
        saveCountdown = 0;
        applyToCriteria();
    }

    /**
     * Mark the configuration dirty. The actual disk write is delayed slightly so that
     * typing or rapidly changing list selections does not perform synchronous IO every time.
     */
    public static synchronized void requestSave() {
        if (INSTANCE == null) load();
        savePending = true;
        saveCountdown = SAVE_DEBOUNCE_TICKS;
    }

    /** Called from the client screen tick to flush a debounced save. */
    public static synchronized void tick() {
        if (!savePending) return;
        if (--saveCountdown <= 0) save();
    }

    /** Persist immediately only if there are unsaved changes pending. */
    public static synchronized void saveIfDirty() {
        if (savePending) {
            save();
        }
    }

    public static synchronized void save() {
        if (INSTANCE == null) INSTANCE = new AutoRollConfig();

        try {
            updateFromCriteria();
            INSTANCE.normalize();
            Path configPath = getConfigPath();
            if (configPath.getParent() != null && !Files.exists(configPath.getParent())) {
                Files.createDirectories(configPath.getParent());
            }

            Path tempPath = configPath.resolveSibling(configPath.getFileName() + ".tmp");
            try {
                try (Writer writer = Files.newBufferedWriter(
                        tempPath,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE)) {
                    GSON.toJson(INSTANCE, writer);
                }

                try {
                    Files.move(tempPath, configPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tempPath, configPath, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tempPath);
            }
            savePending = false;
            saveCountdown = 0;
        } catch (Exception e) {
            // Keep the dirty flag so the next client tick can retry a transient IO failure.
            savePending = true;
            saveCountdown = SAVE_DEBOUNCE_TICKS;
            LOGGER.error("魔法石英花助手配置保存失败!", e);
        }
    }

    public void normalize() {
        selectedAttributes = normalizeResourceIds(selectedAttributes);
        selectedProvideEffects = normalizeResourceIds(selectedProvideEffects);
        selectedImmuneEffects = normalizeResourceIds(selectedImmuneEffects);
        favoriteAttributes = normalizeResourceIds(favoriteAttributes);
        favoriteProvideEffects = normalizeResourceIds(favoriteProvideEffects);
        favoriteImmuneEffects = normalizeResourceIds(favoriteImmuneEffects);
        selectedMods = normalizeNamespaces(selectedMods);

        if (!Double.isFinite(minAttrPercent)) minAttrPercent = DEFAULT_MIN_ATTR_PERCENT;
        if (!Double.isFinite(maxAttrPercent)) maxAttrPercent = DEFAULT_MAX_ATTR_PERCENT;
        if (minAttrPercent > maxAttrPercent) {
            double oldMin = minAttrPercent;
            minAttrPercent = maxAttrPercent;
            maxAttrPercent = oldMin;
        }

        provideEffectFilterType = clampFilterType(provideEffectFilterType);
        immuneEffectFilterType = clampFilterType(immuneEffectFilterType);
        rollIntervalTicks = Math.max(0, Math.min(20, rollIntervalTicks));
    }

    private static int clampFilterType(int value) {
        return Math.max(0, Math.min(2, value));
    }

    private static Set<String> normalizeResourceIds(Set<String> values) {
        Set<String> normalized = new HashSet<>();
        if (values == null) return normalized;

        for (String value : values) {
            if (value == null) continue;
            ResourceLocation id = ResourceLocation.tryParse(value.trim());
            if (id != null) normalized.add(id.toString());
        }
        return normalized;
    }

    private static Set<String> normalizeNamespaces(Set<String> values) {
        Set<String> normalized = new HashSet<>();
        if (values == null) return normalized;

        for (String value : values) {
            if (value == null) continue;
            String namespace = value.trim().toLowerCase(Locale.ROOT);
            if (namespace.matches("[a-z0-9_.-]+")) normalized.add(namespace);
        }
        return normalized;
    }

    private static void applyToCriteria() {
        TargetCriteria criteria = AutoRollManager.INSTANCE.getCriteria();

        criteria.getSelectedAttributes().clear();
        for (String s : INSTANCE.selectedAttributes) {
            ResourceLocation id = ResourceLocation.tryParse(s);
            if (id != null) criteria.getSelectedAttributes().add(id);
        }

        criteria.getSelectedProvideEffects().clear();
        for (String s : INSTANCE.selectedProvideEffects) {
            ResourceLocation id = ResourceLocation.tryParse(s);
            if (id != null) criteria.getSelectedProvideEffects().add(id);
        }

        criteria.getSelectedImmuneEffects().clear();
        for (String s : INSTANCE.selectedImmuneEffects) {
            ResourceLocation id = ResourceLocation.tryParse(s);
            if (id != null) criteria.getSelectedImmuneEffects().add(id);
        }

        criteria.setMinAttrPercent(INSTANCE.minAttrPercent);
        criteria.setMaxAttrPercent(INSTANCE.maxAttrPercent);
    }

    private static void updateFromCriteria() {
        TargetCriteria criteria = AutoRollManager.INSTANCE.getCriteria();

        INSTANCE.selectedAttributes.clear();
        for (ResourceLocation id : criteria.getSelectedAttributes()) {
            INSTANCE.selectedAttributes.add(id.toString());
        }

        INSTANCE.selectedProvideEffects.clear();
        for (ResourceLocation id : criteria.getSelectedProvideEffects()) {
            INSTANCE.selectedProvideEffects.add(id.toString());
        }

        INSTANCE.selectedImmuneEffects.clear();
        for (ResourceLocation id : criteria.getSelectedImmuneEffects()) {
            INSTANCE.selectedImmuneEffects.add(id.toString());
        }

        INSTANCE.minAttrPercent = criteria.getMinAttrPercent();
        INSTANCE.maxAttrPercent = criteria.getMaxAttrPercent();
    }
}
