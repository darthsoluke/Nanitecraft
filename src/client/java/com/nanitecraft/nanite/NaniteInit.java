package com.nanitecraft.nanite;

import com.nanitecraft.nanite.iris.IrisBridge;

public final class NaniteInit {
	private NaniteInit() {}

	public static void initClient() {
		IrisBridge.initialize();
	}
}
