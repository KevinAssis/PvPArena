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


BATCH_COLUMNS = ("partida", "bot", "estacao", "plano", "tick_carga", "insumo", "estado",
                 "produto", "tick_retirada", "ticks_ate_retirada", "tick_fabricacao", "tick_na_mao")


def processing(lines, match=None):
    """Uma linha por carga. Vincula a fabricação ao plano contínuo, sem inferir origem de itens."""
    rows = []
    plans = {}
    pending = {}
    collected = defaultdict(list)
    crafted = defaultdict(dict)
    for event in events(lines):
        game, bot = event["match"], event["actor"]
        if (match and game != match) or not re.fullmatch(r"B\d+", bot):
            continue
        tick = event.get("tick", "")
        if not tick.isdecimal():
            continue
        key = (game, bot)
        hand = event.get("hand")
        for row in crafted[key].pop(hand, ()):
            row["tick_na_mao"] = tick
        if event["event"] != "gear":
            continue
        action, item = event.get("action"), event.get("item", "")
        if action in ("plan", "respawn", "defer") or (action == "detour" and item == "workshop"):
            plan = item if action == "plan" else ""
            if plans.get(key) != plan:
                collected.pop(key, None)
                if key in pending:
                    pending[key]["linked"] = False
            plans[key] = plan
        elif action in ("fuel", "tan_start"):
            if key in pending:
                pending[key]["estado"] = "substituída"
            row = dict.fromkeys(BATCH_COLUMNS, "")
            row.update(partida=game, bot=bot, plano=plans.get(key, ""), tick_carga=tick,
                       estado="pendente", estacao="fornalha" if action == "fuel" else "curtume",
                       insumo=item if action == "fuel" else "", linked=True)
            pending[key] = row
            rows.append(row)
        elif action == "processor_lost":
            if key in pending:
                pending.pop(key)["estado"] = "interrompida"
        elif action in ("smelt", "tan") and key in pending:
            row = pending[key]
            if (action == "smelt") != (row["estacao"] == "fornalha") or int(tick) < int(row["tick_carga"]):
                continue
            pending.pop(key)
            row.update(estado="retirada", produto=item, tick_retirada=tick,
                       ticks_ate_retirada=int(tick) - int(row["tick_carga"]))
            if row["linked"] and row["plano"]:
                collected[key].append(row)
        elif action == "craft" and item and item == plans.get(key):
            batches = collected.pop(key, [])
            for row in batches:
                row["tick_fabricacao"] = tick
            if item.startswith("Weapon_"):
                crafted[key][item] = batches
            plans.pop(key)
    for row in rows:
        del row["linked"]
    return rows


def mining(lines, match=None):
    """Conta eventos observados. Uma coleta ou retirada pode conter várias unidades."""
    rows = {}
    counts = defaultdict(lambda: defaultdict(Counter))
    first_hand = defaultdict(dict)
    for event in events(lines):
        game, bot = event["match"], event["actor"]
        if (match and game != match) or not re.fullmatch(r"B\d+", bot):
            continue
        key = (game, bot)
        if key not in rows:
            rows[key] = dict(partida=game, bot=bot, picaretas=0, descidas=0, desvios=0,
                             blocos=0, coletas_minerio=0, cargas=0, retiradas=0,
                             tick_primeiro_bloco="", tick_primeira_retirada="", oscilacoes=0,
                             retornos_planejados=0, coletas_peles=0, coletas_tecido=0, retiradas_curtume=0,
                             viagens_estacao=0, rotas_confirmadas=0, tentativas_reuso=0, rotas_evitadas=0,
                             potes_labirinto=0, coletas_couro_medio=0,
                             tick_primeiro_pote="", tick_primeiro_couro_medio="")
        hand = event.get("hand", "")
        if hand.startswith("Weapon_") and "tick" in event:
            first_hand[key].setdefault(hand, event["tick"])
        if event["event"] != "gear":
            continue
        row = rows[key]
        action, item = event.get("action"), event.get("item", "")
        if action == "mine":
            row["blocos"] += 1
            counts[key]["blocos_por_tipo"][item] += 1
            if not row["tick_primeiro_bloco"]:
                row["tick_primeiro_bloco"] = event.get("tick", "")
        elif action == "pickup" and item.startswith("Ore_"):
            row["coletas_minerio"] += 1
            counts[key]["coletas"][item] += 1
        elif action == "revisit":
            row["retornos_planejados"] += 1
            counts[key]["destinos_de_retorno"][item] += 1
        elif action == "pot":
            row["potes_labirinto"] += 1
            if not row["tick_primeiro_pote"]:
                row["tick_primeiro_pote"] = event.get("tick", "")
        elif action == "pickup" and item == "Ingredient_Leather_Medium":
            row["coletas_couro_medio"] += 1
            if not row["tick_primeiro_couro_medio"]:
                row["tick_primeiro_couro_medio"] = event.get("tick", "")
        elif action == "pickup" and item.startswith("Ingredient_Hide_"):
            row["coletas_peles"] += 1
        elif action == "pickup" and item.startswith("Ingredient_Fabric_Scrap_"):
            row["coletas_tecido"] += 1
        elif action == "tan":
            row["retiradas_curtume"] += 1
        elif action == "travel" and item == "station":
            row["viagens_estacao"] += 1
        elif action == "route_learned":
            row["rotas_confirmadas"] += 1
        elif action == "route_reuse":
            row["tentativas_reuso"] += 1
        elif action == "route_avoid":
            row["rotas_evitadas"] += 1
        elif action == "fuel":
            row["cargas"] += 1
        elif action == "smelt":
            row["retiradas"] += 1
            counts[key]["fundicao"][item] += 1
            if not row["tick_primeira_retirada"]:
                row["tick_primeira_retirada"] = event.get("tick", "")
        elif action == "ladder_arrive" and item == "down":
            row["descidas"] += 1
        elif action == "detour":
            row["desvios"] += 1
            counts[key]["desvios_por_tipo"][item] += 1
        elif action == "pacing":
            row["oscilacoes"] += 1
        elif action == "defer":
            counts[key]["planos_adiados"][item] += 1
        elif action == "missing":
            counts[key]["insumos_em_falta"][item] += 1
        elif action == "craft":
            if item.startswith("Tool_Pickaxe_"):
                row["picaretas"] += 1
            if item.startswith(("Armor_", "Weapon_", "Tool_")):
                counts[key]["fabricados"][item] += 1
    for key, row in rows.items():
        row["armas_na_mao_por_tick"] = " | ".join(f"{tick} {item}" for item, tick in first_hand[key].items())
        for field in ("blocos_por_tipo", "coletas", "fundicao", "fabricados", "desvios_por_tipo",
                      "destinos_de_retorno", "planos_adiados", "insumos_em_falta"):
            row[field] = " | ".join(f"{n}x {item}" for item, n in sorted(counts[key][field].items()))
    return sorted(rows.values(), key=lambda row: (row["partida"], int(row["bot"][1:])))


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
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--retornos", action="store_true", help="Exportar renascimentos em CSV")
    modes.add_argument("--mineracao", action="store_true", help="Exportar mineração e fabricação por bot em CSV")
    modes.add_argument("--processamento", action="store_true", help="Acompanhar cargas até a fabricação e o uso em CSV")
    args = parser.parse_args()
    read_log = gzip.open if args.log.endswith(".gz") else open
    try:
        with read_log(args.log, "rt", encoding="utf-8", errors="replace") as log:
            if args.retornos or args.mineracao or args.processamento:
                report = processing if args.processamento else (recoveries if args.retornos else mining)
                rows = report(log, args.match)
                if not rows and not args.processamento:
                    parser.error("Nenhum registro para esta seleção")
                writer = csv.DictWriter(sys.stdout, fieldnames=BATCH_COLUMNS if args.processamento else rows[0].keys())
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
