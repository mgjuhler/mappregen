package io.github.mgjuhler.mappregen.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/** The /pregen command tree. */
public final class PregenCommands {
	private PregenCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("pregen")
				.requires(PregenCommands::allowed)
				.then(Commands.literal("sweep")
						.executes(c -> Runs.start(c.getSource(), Mode.SWEEP, OptionalInt.empty(), Optional.empty()))
						.then(Commands.argument("radius", IntegerArgumentType.integer(0, 1_000_000))
								.executes(c -> Runs.start(c.getSource(), Mode.SWEEP,
										OptionalInt.of(IntegerArgumentType.getInteger(c, "radius")), Optional.empty()))))
				.then(Commands.literal("generate")
						.executes(c -> Runs.start(c.getSource(), Mode.GENERATE, OptionalInt.empty(), Optional.empty()))
						.then(Commands.argument("radius", IntegerArgumentType.integer(0, 1_000_000))
								.executes(c -> Runs.start(c.getSource(), Mode.GENERATE,
										OptionalInt.of(IntegerArgumentType.getInteger(c, "radius")), Optional.empty()))))
				.then(Commands.literal("stop").executes(c -> stop(c.getSource()))));
	}

	/** Game masters, and the owner of a singleplayer world even with cheats off. */
	private static boolean allowed(CommandSourceStack src) {
		if (src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
			return true;
		}
		ServerPlayer player = src.getPlayer();
		return player != null && src.getServer().isSingleplayerOwner(player.nameAndId());
	}

	private static int stop(CommandSourceStack src) {
		if (!RunState.of(src.getServer()).active()) {
			src.sendFailure(Messages.tr("mappregen.msg.not_running"));
			return 0;
		}
		Runs.end(src.getServer(), "mappregen.msg.stopped");
		return 1;
	}
}
