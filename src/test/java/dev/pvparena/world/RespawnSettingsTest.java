package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;

import dev.pvparena.persistencia.PvPConfig;

class RespawnSettingsTest {
    private static PvPConfig decode(String json) {
        var rules = BsonDocument.parse(json);
        rules.put("MatchExtras", BsonDocument.parse("{Guardians:false,Hunts:false}"));
        return SettingsProfiles.decodeRules(rules);
    }

    @Test
    void oldProfilesKeepTheirMaximumAndDefaultToZeroMinimum() {
        var inherited = decode("{SpawnRadius:192}");
        var explicit = decode("{SpawnRadius:192,RespawnRadius:96}");

        assertEquals(192, inherited.respawnRadius());
        assertEquals(96, explicit.respawnRadius());
        assertEquals(0, explicit.respawnMinRadius());
    }

    @Test
    void limitsSurviveSavingAndCopyingTheSettings() {
        var configured = decode("{RespawnRadius:90,RespawnMinRadius:60}");
        var copied = new PvPConfig();
        copied.applySettings(SettingsProfiles.decodeRules(SettingsProfiles.rules(configured)));

        assertEquals(60, copied.respawnMinRadius());
        assertEquals(90, copied.respawnRadius());
    }

    @Test
    void profilesRejectMinimumOutsideTheAllowedInterval() {
        assertThrows(IllegalArgumentException.class,
            () -> decode("{RespawnMinRadius:-1}"));
        assertThrows(IllegalArgumentException.class,
            () -> decode("{RespawnRadius:90,RespawnMinRadius:91}"));
    }
}
