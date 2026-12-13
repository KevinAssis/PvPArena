#!/usr/bin/env python3
"""Resume os eventos PvPCombat por partida e participante, sem dependências externas."""

import argparse
import csv
import gzip
import re
import sys
from collections import Counter, defaultdict


def events(lines):
    for line in lines:
        _, marker, payload = line.partition("PvPCombat ")
        if not marker:
            continue
        fields = dict(re.findall(r"(\w+)=([\w.-]+)", payload))
        if {"match", "actor", "target", "event"} <= fields.keys():
            yield fields


def recoveries(lines, match=None):
    """Uma linha por vida observada a partir do renascimento."""
    active = {}
    rows = []
    for fields in events(lines):
        game, bot = fields["match"], fields["actor"]
        if match and game != match:
            continue
        if fields["event"] == "death":
            victim = active.pop((game, fields["target"]), None)
            if victim:
                victim["fim"] = "morte"
        if not bot.startswith("B") or not fields.get("tick", "").isdigit():
            continue
        key = game, bot
        tick = int(fields["tick"])
        if fields["event"] == "gear" and fields.get("action") == "respawn":
            if key in active:
                active[key]["fim"] = "novo retorno"
            active[key] = dict(partida=game, bot=bot, retorno=tick, arma="", ticks_arma="",
                               ticks_ataque_armado="", fim="fim do registro")
            rows.append(active[key])
        row = active.get(key)
        hand = fields.get("hand", "")
        if not row or tick < row["retorno"] or not hand.startswith("Weapon_"):
            continue
        elapsed = tick - row["retorno"]
        if not row["arma"]:
            row.update(arma=hand, ticks_arma=elapsed)
        if fields["event"] == "attack" and row["ticks_ataque_armado"] == "":
            row["ticks_ataque_armado"] = elapsed
    return rows


def summarize(lines):
    matches = defaultdict(lambda: defaultdict(Counter))
    for fields in events(lines):
        stats = matches[fields["match"]]
        actor = stats[fields["actor"]]
        target = stats[fields["target"]]
        event = fields["event"]
        if event == "attack":
            actor["attempts"] += 1
            if fields.get("action") == "arrow":
                actor["arrows"] += 1
        elif event == "hit":
            actor["hits"] += 1
            if fields.get("projectile") == "true":
                actor["projectiles"] += 1
            target["received"] += 1
        elif event == "rune":
            actor["runes"] += 1
        elif event == "team" and fields.get("action") in ("escort", "rescue", "cover"):
            actor[fields["action"]] += 1
        elif event == "block":
            actor["blocks"] += 1
        elif event == "gear" and fields.get("action") in ("respawn", "pickup", "craft", "smelt", "mine", "chop", "fuel"):
            actor[fields["action"]] += 1
        elif event == "death":
            if fields["actor"] != fields["target"]:
                actor["kills"] += 1
            target["deaths"] += 1
    return matches


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", help="Log do servidor em texto ou .gz")
    parser.add_argument("--match", help="Mostrar apenas o identificador de partida indicado")
    parser.add_argument("--retornos", action="store_true", help="Exportar renascimentos em CSV")
    args = parser.parse_args()
    read_log = gzip.open if args.log.endswith(".gz") else open
    try:
        with read_log(args.log, "rt", encoding="utf-8", errors="replace") as log:
            if args.retornos:
                rows = recoveries(log, args.match)
                if not rows:
                    parser.error("Nenhum renascimento registrado para esta seleção")
                writer = csv.DictWriter(sys.stdout, fieldnames=rows[0].keys())
                writer.writeheader()
                writer.writerows(rows)
                return
            matches = summarize(log)
    except (OSError, EOFError) as error:
        parser.error(str(error))
    if not matches or (args.match and args.match not in matches):
        parser.error("Nenhuma partida encontrada com PvPCombat nesse log")
    for match, stats in matches.items():
        if args.match and args.match != match:
            continue
        print(f"Partida {match}")
        print("ID        Tentativas  Flechas  Acertos  Por projétil  Recebidos  Abates  Mortes  Bloqueios  Renasceu  Coletas  Fabricações  Fusões  Minérios  Cortes  Cargas  Runas  Escoltas  Socorros  Coberturas")
        for name, s in sorted(stats.items(), key=lambda item: (item[0][0], len(item[0]), item[0])):
            if name == "-" or not s:
                continue
            attempts = str(s["attempts"]) if name.startswith(("B", "H")) else "-"
            arrows = str(s["arrows"]) if name.startswith("B") else "-"
            print(f'{name:<10}{attempts:>10}{arrows:>9}{s["hits"]:>9}{s["projectiles"]:>14}'
                  f'{s["received"]:>11}{s["kills"]:>8}{s["deaths"]:>8}{s["blocks"]:>11}'
                  f'{s["respawn"]:>10}{s["pickup"]:>9}{s["craft"]:>13}{s["smelt"]:>8}{s["mine"]:>10}{s["chop"]:>8}{s["fuel"]:>8}'
                  f'{s["runes"]:>7}{s["escort"]:>10}{s["rescue"]:>10}{s["cover"]:>12}')


if __name__ == "__main__":
    main()
