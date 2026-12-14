package io.github.waldas1981.mineprism.core.inventory;

/**
 * One inventory action, expressed in player-inventory indices (0–8 hotbar, 9–35 main, 36–39 armour feet→head,
 * 40 offhand). The Minecraft layer converts indices to {@code InventoryMenu} slot numbers via {@link #menuSlot}.
 */
public sealed interface InventoryOp {
	/** Change the selected hotbar slot (no container click). */
	record Select(int hotbar) implements InventoryOp {
	}

	/** Number-key / offhand swap: {@code ContainerInput.SWAP} on {@code from} with button {@code hotbarOr40}. */
	record Swap(int from, int hotbarOr40) implements InventoryOp {
	}

	/** Exchange two arbitrary slots with three {@code PICKUP} clicks (used for armour). */
	record Exchange(int a, int b) implements InventoryOp {
	}

	/** {@code ContainerInput.QUICK_MOVE} (shift-click). */
	record QuickMove(int from) implements InventoryOp {
	}

	/** Maps a player-inventory index to the {@code InventoryMenu} slot number (vanilla layout). */
	static int menuSlot(int inv) {
		if (inv >= 0 && inv <= 8) return 36 + inv;
		if (inv >= 9 && inv <= 35) return inv;
		if (inv >= 36 && inv <= 39) return 8 - (inv - 36); // feet=8, legs=7, chest=6, head=5
		if (inv == 40) return 45;
		throw new IllegalArgumentException("no menu slot for inventory index " + inv);
	}

	/** Button value for a SWAP: hotbar index 0–8, or 40 for the offhand. */
	static int swapButton(int hotbarOr40) {
		if ((hotbarOr40 >= 0 && hotbarOr40 <= 8) || hotbarOr40 == 40) return hotbarOr40;
		throw new IllegalArgumentException("invalid swap target " + hotbarOr40);
	}
}
