package com.nanitecraft;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NaniteCraft implements ModInitializer {
    public static final String MOD_ID = "nanitecraft";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("NaniteCraft initialized");
    }
}


