package net.kinggregv.nologoff;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** The keys and mouse buttons a stand-in can press, with the names used in commands. */
public enum Key implements StringRepresentable {
	W("w", "W (walk forward)"),
	S("s", "S (walk back)"),
	A("a", "A (walk left)"),
	D("d", "D (walk right)"),
	SHIFT("shift", "Shift (sneak)"),
	CTRL("ctrl", "Ctrl (sprint)"),
	SPACE("space", "Space (jump)"),
	LEFT_CLICK("left_click", "left click"),
	RIGHT_CLICK("right_click", "right click");

	public static final Codec<Key> CODEC = StringRepresentable.fromEnum(Key::values);

	private final String id;
	private final String label;

	Key(String id, String label) {
		this.id = id;
		this.label = label;
	}

	@Override
	public String getSerializedName() {
		return this.id;
	}

	public String label() {
		return this.label;
	}

	public boolean walks() {
		return this == W || this == S || this == A || this == D;
	}
}
