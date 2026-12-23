"""Regression tests for processing reports. Run with python3 scripts/test_bot_combat.py."""
from pathlib import Path
from runpy import run_path
import unittest


processing = run_path(str(Path(__file__).with_name("bot-combat.py")))["processing"]


def line(tick, action, item, bot="B1", game="one", hand="-"):
    return (f"PvPCombat match={game} actor={bot} target=- tick={tick} event=gear "
            f"action={action} item={item} hand={hand}")


class ProcessingTests(unittest.TestCase):
    def test_multiple_loads_match_only_the_continuous_plan(self):
        weapon = "Weapon_Daggers_Thorium"
        rows = processing([
            line(1, "plan", weapon),
            line(2, "fuel", "Wood"),
            line(5, "smelt", "Bar"),
            line(5, "fuel", "Coal"),
            line(9, "smelt", "Bar"),
            line(11, "craft", "Tool_Hatchet_Crude"),
            line(14, "craft", weapon),
            line(14, "plan", "Armor", hand=weapon),
        ])
        self.assertEqual([3, 4], [row["ticks_ate_retirada"] for row in rows])
        self.assertEqual(["14", "14"], [row["tick_fabricacao"] for row in rows])
        self.assertEqual(["14", "14"], [row["tick_na_mao"] for row in rows])

    def test_other_players_matches_and_station_types_cannot_finish_a_load(self):
        lines = [
            line(1, "fuel", "Wood"),
            line(2, "smelt", "Bar", bot="B2"),
            line(3, "smelt", "Bar", game="two"),
            line(4, "tan", "Leather"),
            line(5, "tan_start", "Leather", game="two"),
            line(6, "tan", "Leather", game="two"),
        ]
        rows = processing(lines)
        self.assertEqual(["pendente", "retirada"], [row["estado"] for row in rows])
        self.assertEqual("curtume", rows[1]["estacao"])
        self.assertEqual([rows[0]], processing(lines, "one"))

    def test_workshop_timeout_separates_two_attempts_at_the_same_recipe(self):
        rows = processing([
            line(1, "plan", "Armor"),
            line(2, "fuel", "Wood"),
            line(3, "smelt", "Bar"),
            line(4, "detour", "workshop"),
            line(5, "plan", "Armor"),
            line(6, "craft", "Armor"),
        ])
        self.assertEqual("", rows[0]["tick_fabricacao"])

    def test_replacement_interruption_and_respawn(self):
        rows = processing([
            line(1, "plan", "Armor"),
            line(2, "fuel", "Wood"),
            line(3, "fuel", "Coal"),
            line(4, "processor_lost", "Bar"),
            line(5, "fuel", "Stick"),
            line(6, "respawn", "-"),
            line(7, "smelt", "Bar"),
            line(8, "plan", "Armor"),
            line(9, "craft", "Armor"),
        ])
        self.assertEqual(["substituída", "interrompida", "retirada"], [row["estado"] for row in rows])
        self.assertTrue(all(row["tick_fabricacao"] == "" for row in rows))


if __name__ == "__main__":
    unittest.main()
