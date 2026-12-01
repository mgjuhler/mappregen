package io.github.mgjuhler.mappregen.client;

import io.github.mgjuhler.mappregen.MapPregen;
import io.github.mgjuhler.mappregen.core.config.DimensionSettings;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The settings screen (Mod Menu, built with Cloth Config). */
public final class ConfigScreenBuilder {
	private ConfigScreenBuilder() {
	}

	public static Screen build(Screen parent) {
		MapPregenConfig cfg = MapPregen.config();
		MapPregenConfig defaults = new MapPregenConfig();
		ConfigBuilder builder = ConfigBuilder.create()
				.setParentScreen(parent)
				.setTitle(Component.translatable("mappregen.config.title"))
				.setSavingRunnable(MapPregen::saveConfig);
		ConfigEntryBuilder e = builder.entryBuilder();

		ConfigCategory area = builder.getOrCreateCategory(Component.translatable("mappregen.config.category.area"));
		addDimension(area, e, "mappregen.dim.overworld", cfg.overworld, defaults.overworld);
		addDimension(area, e, "mappregen.dim.nether", cfg.nether, defaults.nether);
		addDimension(area, e, "mappregen.dim.end", cfg.end, defaults.end);

		ConfigCategory speed = builder.getOrCreateCategory(Component.translatable("mappregen.config.category.speed"));
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.chunks_per_tick"), cfg.chunksPerTick, 1, 64)
				.setDefaultValue(defaults.chunksPerTick).setSaveConsumer(v -> cfg.chunksPerTick = v).build());
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.throttle_target_ms"), cfg.throttleTargetMs, 0, 200)
				.setDefaultValue(defaults.throttleTargetMs).setSaveConsumer(v -> cfg.throttleTargetMs = v).build());
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.max_blocks_per_tick"), cfg.maxBlocksPerTick, 1, 64)
				.setDefaultValue(defaults.maxBlocksPerTick).setSaveConsumer(v -> cfg.maxBlocksPerTick = v).build());
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.wait_radius"), cfg.waitRadius, 0, 32)
				.setDefaultValue(defaults.waitRadius).setSaveConsumer(v -> cfg.waitRadius = v)
				.setTextGetter(v -> v == 0 ? Component.translatable("mappregen.config.auto") : Component.literal(String.valueOf(v)))
				.build());
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.wait_timeout_seconds"), cfg.waitTimeoutSeconds, 1, 120)
				.setDefaultValue(defaults.waitTimeoutSeconds).setSaveConsumer(v -> cfg.waitTimeoutSeconds = v).build());
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.min_dwell_ticks"), cfg.minDwellTicks, 0, 100)
				.setDefaultValue(defaults.minDwellTicks).setSaveConsumer(v -> cfg.minDwellTicks = v).build());
		speed.addEntry(e.startIntSlider(Component.translatable("mappregen.config.lookahead_bands"), cfg.lookaheadBands, 1, 10)
				.setDefaultValue(defaults.lookaheadBands).setSaveConsumer(v -> cfg.lookaheadBands = v).build());

		speed.addEntry(e.startBooleanToggle(Component.translatable("mappregen.config.look_up"), cfg.lookUpWhileFlying)
				.setDefaultValue(defaults.lookUpWhileFlying).setSaveConsumer(v -> cfg.lookUpWhileFlying = v).build());

		ConfigCategory display = builder.getOrCreateCategory(Component.translatable("mappregen.config.category.display"));
		display.addEntry(e.startBooleanToggle(Component.translatable("mappregen.config.show_boss_bar"), cfg.showBossBar)
				.setDefaultValue(defaults.showBossBar).setSaveConsumer(v -> cfg.showBossBar = v).build());
		display.addEntry(e.startBooleanToggle(Component.translatable("mappregen.config.chat_per_band"), cfg.chatPerBand)
				.setDefaultValue(defaults.chatPerBand).setSaveConsumer(v -> cfg.chatPerBand = v).build());

		return builder.build();
	}

	private static void addDimension(ConfigCategory category, ConfigEntryBuilder e, String nameKey,
			DimensionSettings dim, DimensionSettings defaults) {
		Component name = Component.translatable(nameKey);
		category.addEntry(e.startIntField(Component.translatable("mappregen.config.radius", name), dim.radiusBlocks)
				.setMin(0).setMax(1_000_000)
				.setDefaultValue(defaults.radiusBlocks).setSaveConsumer(v -> dim.radiusBlocks = v).build());
		category.addEntry(e.startIntField(Component.translatable("mappregen.config.center_x", name), dim.centerX)
				.setMin(-29_000_000).setMax(29_000_000)
				.setDefaultValue(defaults.centerX).setSaveConsumer(v -> dim.centerX = v).build());
		category.addEntry(e.startIntField(Component.translatable("mappregen.config.center_z", name), dim.centerZ)
				.setMin(-29_000_000).setMax(29_000_000)
				.setDefaultValue(defaults.centerZ).setSaveConsumer(v -> dim.centerZ = v).build());
		category.addEntry(e.startIntField(Component.translatable("mappregen.config.fly_y", name), dim.flyY)
				.setMin(-64).setMax(512)
				.setDefaultValue(defaults.flyY).setSaveConsumer(v -> dim.flyY = v).build());
	}
}
