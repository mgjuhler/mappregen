package io.github.mgjuhler.mappregen.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/** The /pregen command tree. All behaviour lives in {@link Runs}. */
public final class PregenCommands {
	private static final int MAX_RADIUS = 1_000_000;
	private static final int MAX_COORD = 29_000_000;

	private PregenCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("pregen")
				.requires(PregenCommands::allowed)
				.then(runCommand("start", Mode.BOTH))
				.then(runCommand("generate", Mode.GENERATE))
				.then(runCommand("sweep", Mode.SWEEP))
				.then(Commands.literal("pause").executes(c -> Runs.pauseCommand(c.getSource())))
				.then(Commands.literal("resume").executes(c -> Runs.resume(c.getSource())))
				.then(Commands.literal("stop").executes(c -> Runs.stopCommand(c.getSource())))
				.then(Commands.literal("status").executes(c -> Runs.status(c.getSource())))
				.then(Commands.literal("speed")
						.then(Commands.argument("chunksPerTick", IntegerArgumentType.integer(1, 64))
								.executes(c -> Runs.speed(c.getSource(),
										IntegerArgumentType.getInteger(c, "chunksPerTick"), OptionalInt.empty()))
								.then(Commands.argument("blocksPerTick", IntegerArgumentType.integer(1, 64))
										.executes(c -> Runs.speed(c.getSource(),
												IntegerArgumentType.getInteger(c, "chunksPerTick"),
												OptionalInt.of(IntegerArgumentType.getInteger(c, "blocksPerTick")))))))
				.then(Commands.literal("mark-swept")
						.then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
								.executes(c -> Runs.markSwept(c.getSource(), IntegerArgumentType.getInteger(c, "radius")))))
				.then(Commands.literal("reset")
						.executes(c -> Runs.reset(c.getSource(), c.getSource().getLevel(), false))
						.then(Commands.literal("confirm")
								.executes(c -> Runs.reset(c.getSource(), c.getSource().getLevel(), true))
								.then(Commands.argument("dimension", DimensionArgument.dimension())
										.executes(c -> Runs.reset(c.getSource(),
												DimensionArgument.getDimension(c, "dimension"), true))))
						.then(Commands.argument("dimension", DimensionArgument.dimension())
								.executes(c -> Runs.reset(c.getSource(),
										DimensionArgument.getDimension(c, "dimension"), false)))));
	}

	/** start / generate / sweep all take the same optional arguments: radius, then centre x and z. */
	private static LiteralArgumentBuilder<CommandSourceStack> runCommand(String name, Mode mode) {
		return Commands.literal(name)
				.executes(c -> Runs.start(c.getSource(), mode, OptionalInt.empty(), Optional.empty()))
				.then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
						.executes(c -> Runs.start(c.getSource(), mode,
								OptionalInt.of(IntegerArgumentType.getInteger(c, "radius")), Optional.empty()))
						.then(Commands.argument("centerX", IntegerArgumentType.integer(-MAX_COORD, MAX_COORD))
								.then(Commands.argument("centerZ", IntegerArgumentType.integer(-MAX_COORD, MAX_COORD))
										.executes(c -> Runs.start(c.getSource(), mode,
												OptionalInt.of(IntegerArgumentType.getInteger(c, "radius")),
												Optional.of(new int[] {
														IntegerArgumentType.getInteger(c, "centerX"),
														IntegerArgumentType.getInteger(c, "centerZ")}))))));
	}

	/** Game masters, and the owner of a singleplayer world even with cheats off. */
	private static boolean allowed(CommandSourceStack src) {
		if (src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
			return true;
		}
		ServerPlayer player = src.getPlayer();
		return player != null && src.getServer().isSingleplayerOwner(player.nameAndId());
	}
}
