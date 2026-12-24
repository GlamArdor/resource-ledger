package com.glamardor.resourceledger.test;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.gui.ImportScreen;
import com.glamardor.resourceledger.gui.LedgerScreen;
import com.glamardor.resourceledger.storage.Storage;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

/** Imports a list, scans a chest in an area, opens the crafting table and the furnace with real input. */
public final class LedgerGameTest implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext ctx) {
		TestLog log = new TestLog("Resource Ledger 26.4");
		log.startup(ctx);
		try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
			sp.getConnection().waitForChunksRender();
			sp.getServer().runCommand("time set noon");
			sp.getServer().runCommand("gamemode survival @a");
			sp.getServer().runCommand("tp @a 0.5 -60 0.5 0 0");
			sp.getServer().runCommand("recipe give @a *");
			// room for the panel beside the container, as on a usual screen
			ctx.runOnClient(mc -> mc.options.guiScale().set(2));
			if (ctx.computeOnClient(mc -> mc.getWindow().getScreenWidth()) != 1280) {
				ctx.getInput().resizeWindow(1280, 720);
			}
			ctx.waitTicks(20);

			// Fuel times now come from the item's cooking_fuel component
			Class<?> fuels = Class.forName("com.glamardor.resourceledger.gui.Fuels");
			Method burn = fuels.getDeclaredMethod("burnDuration", ItemStack.class);
			burn.setAccessible(true);
			log.eq("coal burns 1600 ticks", burn.invoke(null, new ItemStack(Items.COAL)), 1600);
			log.eq("oak planks burn 300 ticks", burn.invoke(null, new ItemStack(Items.OAK_PLANKS)), 300);
			log.eq("stone is no fuel", burn.invoke(null, new ItemStack(Items.STONE)), 0);

			// Litematica present but without a list: the reflection must find its classes and say "nothing"
			Object litematica = ctx.computeOnClient(mc -> com.glamardor.resourceledger.data.Litematica.class
					.getMethod("read", boolean.class).invoke(null, false));
			log.info("litematica read: " + litematica);
			log.check("Litematica reflection finds its classes", !String.valueOf(litematica).contains("failed"));

			// import a list from a file through the import screen
			Path file = Files.createTempFile("ledger", ".txt");
			Files.writeString(file, "Glass 16\nOak Planks 40\nCrafting Table 2\nTorch 32\n");
			ctx.setScreen(() -> new ImportScreen(null));
			ctx.waitTicks(5);
			ctx.runOnClient(mc -> {
				Method read = ImportScreen.class.getDeclaredMethod("readFile", Path.class);
				read.setAccessible(true);
				read.invoke(mc.gui.screen(), file);
			});
			ctx.waitTicks(5);
			ctx.takeScreenshot("ledger-import");
			ctx.clickScreenButton("resourceledger.import.save");
			ctx.waitTicks(10);
			log.check("list saved and active: " + ListStore.names(), ListStore.active() != null);
			log.check("a plan is worked out", ctx.computeOnClient(mc -> Ledger.plan()) != null);
			ctx.setScreen(() -> null);
			ctx.waitTicks(5);

			// a chest inside an area, opened by hand, counts
			sp.getServer().runCommand("setblock 1 -60 3 minecraft:chest{Items:[{Slot:0b,id:\"minecraft:oak_planks\",count:30}]}");
			sendCommand(ctx, "ledger area around 6");
			ctx.waitTicks(10);
			log.check("an area set up", ctx.computeOnClient(mc -> !Storage.areas().isEmpty()));
			ctx.getInput().lookAt(new BlockPos(1, -60, 3));
			ctx.waitTicks(5);
			ctx.takeScreenshot("ledger-unscanned-chest");
			ctx.getInput().pressKey(options -> options.keyUse);
			ctx.waitForScreen(ContainerScreen.class);
			ctx.waitTicks(10);
			ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
			ctx.waitForScreen(null);
			ctx.waitTicks(10);
			long planks = ctx.computeOnClient(mc -> Ledger.stock().getOrDefault("minecraft:oak_planks", 0L));
			log.eq("chest planks counted", planks, 30L);
			ctx.takeScreenshot("ledger-scanned-chest");

			// the HUD list
			sendCommand(ctx, "ledger hud");
			ctx.waitTicks(5);
			ctx.takeScreenshot("ledger-hud-hidden");
			sendCommand(ctx, "ledger hud");
			ctx.waitTicks(5);

			// the crafting table panel
			sp.getServer().runCommand("give @a minecraft:oak_log 4");
			sp.getServer().runCommand("give @a minecraft:coal 8");
			sp.getServer().runCommand("give @a minecraft:sand 16");
			sp.getServer().runCommand("setblock -1 -60 3 minecraft:crafting_table");
			ctx.waitTicks(5);
			ctx.getInput().lookAt(new BlockPos(-1, -60, 3));
			ctx.waitTicks(5);
			ctx.getInput().pressKey(options -> options.keyUse);
			ctx.waitForScreen(CraftingScreen.class);
			ctx.waitTicks(10);
			ctx.takeScreenshot("ledger-crafting");
			// a click on the first row of the panel lays out its recipe
			clickFirstRow(ctx);
			ctx.waitTicks(20);
			log.check("click on the panel puts logs into the grid", ctx.computeOnClient(mc -> {
				var menu = ((net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.gui.screen()).getMenu();
				for (int slot = 1; slot <= 9; slot++) {
					if (menu.getSlot(slot).getItem().is(Items.OAK_LOG)) {
						return true;
					}
				}
				return false;
			}));
			ctx.takeScreenshot("ledger-crafting-clicked");
			ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
			ctx.waitForScreen(null);

			// the furnace panel
			sp.getServer().runCommand("setblock 0 -60 4 minecraft:furnace");
			ctx.waitTicks(5);
			ctx.getInput().lookAt(new BlockPos(0, -60, 4));
			ctx.waitTicks(5);
			ctx.getInput().pressKey(options -> options.keyUse);
			ctx.waitForScreen(FurnaceScreen.class);
			ctx.waitTicks(10);
			ctx.takeScreenshot("ledger-furnace");
			clickFirstRow(ctx);
			ctx.waitTicks(30);
			log.check("click on the panel puts sand into the furnace", ctx.computeOnClient(mc ->
					((net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.gui.screen()).getMenu().getSlot(0).getItem().is(Items.SAND)));
			String fuel = ctx.computeOnClient(mc ->
					((net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.gui.screen()).getMenu().getSlot(1).getItem().toString());
			log.check("and coal for it into the fuel slot: " + fuel, fuel.contains("coal"));
			ctx.takeScreenshot("ledger-furnace-clicked");
			ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
			ctx.waitForScreen(null);

			ctx.setScreen(() -> new LedgerScreen(null));
			ctx.waitTicks(10);
			ctx.takeScreenshot("ledger-screen");
			// both settings screens: Cloth Config's and the built-in one
			ctx.setScreen(() -> com.glamardor.resourceledger.gui.ConfigScreenFactory.create(null));
			ctx.waitTicks(10);
			String shown = ctx.computeOnClient(mc -> mc.gui.screen().getClass().getName());
			log.check("Cloth settings screen opens: " + shown, shown.contains("clothconfig"));
			ctx.takeScreenshot("ledger-settings-cloth");
			ctx.setScreen(() -> new com.glamardor.resourceledger.gui.FallbackConfigScreen(null));
			ctx.waitTicks(10);
			ctx.takeScreenshot("ledger-settings-builtin");
			ctx.setScreen(() -> null);
			ctx.waitTicks(5);
		} catch (Throwable e) {
			log.fail("crashed: " + e);
			e.printStackTrace();
		}
		log.finish();
	}

	/** Clicks the first row of the panel, which sits right of the container when there is room. */
	private static void clickFirstRow(ClientGameTestContext ctx) {
		double[] at = ctx.computeOnClient(mc -> {
			var acc = (com.glamardor.resourceledger.mixin.HandledScreenAccessor) mc.gui.screen();
			double scale = mc.getWindow().getGuiScale();
			int x = acc.resourceledger$x() + acc.resourceledger$backgroundWidth() + 4 + 20;
			int y = acc.resourceledger$y() + 14 + 9;
			return new double[] {x * scale, y * scale};
		});
		ctx.getInput().setCursorPos(at[0], at[1]);
		ctx.waitTicks(2);
		ctx.getInput().pressMouse(0);
	}

	private static void sendCommand(ClientGameTestContext ctx, String command) {
		ctx.runOnClient(mc -> mc.player.connection.sendCommand(command));
		ctx.waitTicks(3);
	}
}
