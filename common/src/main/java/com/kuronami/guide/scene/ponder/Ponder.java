// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/Ponder.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder;

import java.util.Random;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.kuronami.guide.scene.catnip.lang.LangBuilder;
import com.kuronami.guide.scene.catnip.net.CatnipPackets;
import net.minecraft.resources.ResourceLocation;

public class Ponder {

	public static final String MOD_ID = "ponder";
	public static final String MOD_NAME = "Ponder";
	public static final Logger LOGGER = LogManager.getLogger(MOD_NAME);
	public static final Random RANDOM = new Random();

	public static LangBuilder lang() {
		return new LangBuilder(MOD_ID);
	}

	public static ResourceLocation asResource(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}

	public static void init() {
		CatnipPackets.register();
	}

}
