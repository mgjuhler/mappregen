package io.github.mgjuhler.mappregen.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Placeholder until Task 11; proves the client boots with the mod. */
public class MapPregenGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext ctx) {
		ctx.waitTicks(20);
	}
}
