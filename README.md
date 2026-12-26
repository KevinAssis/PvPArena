# PvPArena

[English](#english) · [Português do Brasil](#português-do-brasil) · [Screenshots / Capturas](#screenshots--capturas)

![Floating islands linked by wooden bridges, with elevated mazes supported by stone pillars](docs/screenshots/floating-islands.webp)

## Screenshots / Capturas

Screenshots from a local Hytale 0.8.1 session with six AI competitors. Click an image to view it at full size.

Capturas de uma sessão local no Hytale 0.8.1 com seis bots competidores. Clique em uma imagem para vê-la em tamanho maior.

| Arena objective and live standings / Objetivo de arena e placar ao vivo | Island map and route markers / Mapa das ilhas e pontos de travessia |
| --- | --- |
| [![Arena race with a countdown and AI competitors in the HUD](docs/screenshots/arena-round.webp)](docs/screenshots/arena-round.webp) | [![Map with bridges, workshops, travel stations and an arena objective](docs/screenshots/world-map.webp)](docs/screenshots/world-map.webp) |
| **AI and profile settings / Configuração dos bots e perfis** | **Match results / Resultado da partida** |
| [![Advanced settings for bot count, difficulty and abilities with JSON profile controls](docs/screenshots/bot-settings.webp)](docs/screenshots/bot-settings.webp) | [![Final standings after two arena rounds with points scored by three bots](docs/screenshots/match-results.webp)](docs/screenshots/match-results.webp) |

## English

PvPArena is a server-side PvP mod for Hytale. A match starts with players spread across a world of floating islands. Explore, gather and craft equipment, or head for the next arena. The same world can host solo practice with AI competitors or matches between teams of human players and bots.

### What you can play

- **Matches and scoring.** Play individually or in teams. Win through kills, arena points or both. Arena rounds can be races to a destination, contests to hold an arena, or relays that involve collecting and delivering an artifact. The HUD shows standings, direction and timers. In artifact relays, it guides each player to the pickup point and switches to the arena as soon as they collect the artifact. Players can review score history and vote to end a match.
- **Combat rules.** Choose which kills and deaths count. Configure health and damage bonuses and penalties per event or by total score, with optional negative scores. Crafting workshops have protected zones. Participants start with a wooden hatchet and one pair of crude daggers by default. The starting kit is configurable, including a crude sword and wooden shield option. Starting and respawn distances and the maximum distance to a selected arena are independently configurable.
- **AI competitors.** Player bots appear on the scoreboard, join teams, gather resources, mine, craft and smelt equipment. They can use bows, hookshots, gliders and short bridge repairs when enabled. They interrupt crafting when attacked, compare equipment and health, and try to fight their way out of a stalled retreat. Set their number, difficulty (1–10), aggression and attack preference. Attack preference controls willingness to fight when outmatched, from retreat at 0 to accepting the fight at 100. The default is 50. Levels 6–10 add faster equipment progression, defense timing, finishing attacks, team support and target selection. Stat and combat-speed modifiers are optional. Player bots equip the selected starting weapon on their first spawn. Humans and bots receive the kit once per match.
- **Maze loot.** On new islands, each eligible pot has a 15% chance to drop three pieces of medium leather for humans and bots alike. Existing worlds keep their original loot rules. To change the chance, open the advanced loot settings in `/pvp`.
- **Wildlife and encounters.** Hunters are wandering creatures with configurable equipment, health, damage and combat speed. Choose whether they pursue human players only or also player bots. The world can also generate other wildlife, hunting contracts, arena guardians with shared rewards and scrap merchants.
- **World generation and travel.** Configure island shapes, layers, biomes, bridges, caves, ores, sky mazes, support pillars, workshops, vegetation, water, lava and loot. Hookshot anchors along bridges and island edges, launch pads, gliders and a crystal-based transit network connect destinations. The map can show discovered arenas, workshops and stations.

### Team tactics and score history

Bots can escort artifact carriers, cover retreats, flank rivals and share control of the arena. They can craft Enrage and Poison Imbue at powered goblin workbenches. With combat logging enabled, run `python3 scripts/bot-combat.py server.log` to review attacks, rune activations and assists.

In `/pvphistory`, use the top buttons to switch participants and the bottom buttons to browse events. The history includes players who left and remains available until the next match starts.

### Install and start a match

Download the JAR from [GitHub Releases](https://github.com/KevinAssis/PvPArena/releases).

1. Put the JAR in `UserData/Mods` for a local world, or in the dedicated server's `mods/` folder. Enable **PvPArena** for the local world and restart the server after updating the JAR. Development and gameplay checks used the Hytale 0.8 series, including 0.8.1.
2. Run `/pvpislands` (or `/ilhas`) to enter an open or saved instance. If none exists, a server operator (OP) can create it with the same command. The islands and match settings persist across restarts. Use `/instance spawn PvP_Ilhas` to create a separate instance.
3. Open `/pvp`, choose the rules and start the match. The HUD, menus, and command feedback follow your Hytale client language for English and Brazilian Portuguese. Rejoin after changing the client language to reload all labels.

Use a dedicated match world. Starting a match clears the inventories of players present in that world. At the end of the match, players enter Creative mode with their existing permissions. The original Portuguese commands remain available.

| Command | Use |
| --- | --- |
| `/pvp` | Open the match and configuration menu |
| `/pvpislands` · `/ilhas` | Enter the floating islands |
| `/pvpstandings` · `/pvphistory` | View standings and full match score histories for players and bots |
| `/pvpteam <number>` · `/pvpvote` | Choose a team in manual mode or vote to end the match |
| `/pvphunt <creature>` · `/pvpcontract` | Look up creature information and hunting contracts |
| `/pvplaunch` · `/pvproute` | Launch from a station or travel between stations |

Between matches, open **/pvp → Advanced settings → Islands** to set the minimum and maximum respawn distances in blocks. Both limits apply to humans and bots after death. Distance is measured in 3D from the center of living humans, or from the islands’ starting point if nobody is alive. If the range has no safe spot, humans return to the world spawn and bots retry the search.

Admins with `killnerdado.pvp.resetworld` can edit terrain rules and preview the seed from **Advanced settings**. The editor can export and import named JSON profiles for rules and terrain. Replacing an existing profile requires confirmation. **Regenerate terrain** discards generated chunks in the island instance and rebuilds them using the same seed. Back up builds you want to keep before using it.

For saves using the earlier **PvP** build, close the world, replace the old JAR and enable **PvPArena**. The mod identifier changed from `KillNERDADO:PvP` to `PvPArena:PvPArena`. The world generator, terrain profiles and asset IDs retain their existing names. Newly generated chunks grow native trees that yield logs and fall when the base is cut. Click the transit crystal away from a station to see the closest loaded station’s direction, elevation and distance.

### Network diagnostics

Admins with `pvparena.network` can check both settings with `/pvpnetwork`. Both default to on.
The server saves changes in `mods/PvPArena_PvPArena/network.properties`.

- `/pvpnetwork --ativo=false` turns off the optimizations and keeps the current logging setting.
- `/pvpnetwork --logs=false` stops diagnostic logging.
- `/pvpnetwork --ativo=true --logs=true` turns both back on.

On the islands, the scoreboard skips unchanged fields and station markers reuse nearby terrain calculations.
When a remote connection stays slow, the server temporarily limits new terrain sent to that player.
Terrain may appear more slowly. View distance and combat rules stay the same.

Look for `PvPNet` in the server log. Compare `rawMs`, `directMs` and `tickMs` with the traffic rates
in bytes per second for entities, interactions, blocks and assets. A rate of -1 means a counter
was unavailable or reset. The server cannot measure when a client displays an event.

### Build

Use JDK 25 and the `HytaleServer.jar` supplied by a compatible Hytale installation. Set the environment variable `HYTALE_SERVER_JAR` to that file, then run:

```sh
./gradlew build
```

On Windows, run `gradlew.bat build`. The resulting JAR is in `build/libs/`.

### Development and reuse

The project was developed with extensive use of large language models for writing and reviewing code, documentation and test scenarios. Issues, bug reports, gameplay experiments and pull requests are welcome.

The original mod code and assets are available under the [MIT License](LICENSE). You can fork the project, adapt its code or ideas for another mod and redistribute your version, including commercially. Keep the copyright and license notices when redistributing code. The mod references Hytale assets from the installed game. PvPArena is an independent project for Hytale. See the [third-party notices](THIRD-PARTY-NOTICES.txt).

## Português do Brasil

PvPArena é um mod de servidor para partidas PvP no Hytale. A partida começa com os jogadores espalhados por ilhas flutuantes. Explore, reúna recursos e fabrique equipamento ou siga para a próxima arena. O mesmo mundo permite treinar sozinho contra bots ou montar equipes com jogadores humanos e IAs.

### O que dá para jogar

- **Partidas e placar.** Jogue individualmente ou por times. Vença por abates, pontos de arena ou pela soma dos dois. As rodadas podem ser corridas até uma arena, disputas pelo domínio da área ou revezamentos com coleta e entrega de artefato. O HUD mostra placar, direção e cronômetro. No revezamento, guia cada jogador até o ponto de coleta e passa a indicar a arena assim que ele pega o artefato. Há histórico de pontos e votação para encerrar a partida.
- **Regras de combate.** Escolha quais abates e mortes contam. Configure bônus e penalidades de vida e dano por evento ou pelo total do placar, com pontuação negativa opcional. As oficinas têm áreas protegidas. Por padrão, cada participante começa com um machado de madeira e um par de adagas rudimentares. O kit inicial é configurável e pode trazer espada rudimentar e escudo de madeira. Ajuste separadamente as distâncias de nascimento, renascimento e escolha de arena.
- **Bots competidores.** Os bots jogadores entram no placar e nos times. Recolhem recursos, mineram, fabricam equipamento e usam fornalhas. Podem usar arcos, ganchos, planadores e reparar vãos curtos de pontes. Interrompem a fabricação quando atacados, avaliam equipamento e vida e tentam abrir passagem quando o recuo trava. Ajuste quantidade, dificuldade e agressividade. Modificadores de atributos e cadência de combate são opcionais. Os bots já nascem empunhando a arma selecionada para o kit inicial. Humanos e bots recebem o kit uma única vez por partida.
- **Saques do labirinto.** Nas novas ilhas, cada pote elegível tem 15% de chance de dar três unidades de couro médio para jogadores e bots. Mundos existentes mantêm a regra anterior. Ajuste a chance em **/pvp → Configuração avançada → Saques**.
- **Fauna e encontros.** Caçadores são criaturas errantes com equipamento, vida, dano e cadência configuráveis. Podem perseguir só humanos ou também bots jogadores. O mundo também pode gerar fauna, contratos de caça, guardiões de arena com saque compartilhado e mercadores de sucata.
- **Geração e travessia.** Configure forma das ilhas, camadas, biomas, pontes, cavernas, minérios, labirintos elevados, pilares, oficinas, vegetação, água, lava e saque. Âncoras de gancho em pontes e bordas de ilhas, estações de impulso, planadores e um cristal de travessia conectam locais. O mapa pode mostrar arenas, oficinas e estações descobertas.

### Táticas de equipe e histórico de pontos

Os bots podem escoltar portadores do artefato, cobrir retiradas, flanquear rivais e dividir a defesa da arena. Podem fabricar Fúria e veneno em bancadas goblins com energia. Com o registro de combate ligado, use `python3 scripts/bot-combat.py server.log` para conferir ataques, ativações de runas e apoio aos aliados.

Em `/pvphistorico`, os botões superiores trocam o participante e os inferiores percorrem os eventos. O histórico inclui quem saiu e fica disponível até começar a próxima partida.

### Instalar e iniciar uma partida

Baixe o JAR em [GitHub Releases](https://github.com/KevinAssis/PvPArena/releases).

1. Coloque o JAR em `UserData/Mods` para um mundo local ou em `mods/` no servidor dedicado. Habilite **PvPArena** no mundo local e reinicie o servidor depois de atualizar o JAR. A série 0.8 do Hytale foi usada para o desenvolvimento e os testes, incluindo a versão 0.8.1.
2. Use `/ilhas` para entrar nas ilhas abertas ou salvas. Se nenhuma instância existir, um operador (OP) pode criá-la com o mesmo comando. As ilhas e as configurações da partida persistem entre sessões. Use `/instance spawn PvP_Ilhas` para criar uma instância separada.
3. Abra `/pvp`, escolha as regras e inicie a partida.

| Comando | Uso |
| --- | --- |
| `/pvp` | Abrir o menu da partida e das configurações |
| `/ilhas` | Entrar nas ilhas flutuantes |
| `/pvpplacar` · `/pvphistorico` | Ver o placar e o histórico completo da partida para humanos e bots |
| `/pvptime <número>` · `/pvpvotar` | Escolher o time no modo manual ou votar pelo fim da partida |
| `/pvpcaca` · `/pvpcontrato` | Consultar criaturas e contratos de caça |
| `/pvpimpulso` · `/pvprota` | Usar uma estação de impulso ou viajar entre estações |

Entre partidas, abra **/pvp → Configuração avançada → Ilhas** para ajustar as distâncias mínima e máxima de renascimento em blocos. Os dois limites valem para humanos e bots após a morte. A distância é medida em 3D a partir do centro dos humanos vivos ou do ponto inicial das ilhas se ninguém estiver vivo. Se a faixa não tiver um ponto seguro, humanos voltam ao ponto de chegada do mundo e bots repetem a busca.

Administradores com `killnerdado.pvp.resetworld` podem editar o terreno e visualizar a seed em **Configuração avançada**. O editor importa e exporta perfis JSON com regras e terreno. Sobrescrever um perfil existente exige confirmação. **Regerar terreno** descarta os chunks gerados na instância das ilhas e os recria com a mesma seed. Faça uma cópia das construções que quiser preservar antes de usar a opção.

Para atualizar um mundo que usava o antigo **PvP**, feche o mundo, substitua o JAR anterior e habilite **PvPArena**. O identificador do mod mudou de `KillNERDADO:PvP` para `PvPArena:PvPArena`. O gerador, os perfis de terreno e os IDs dos assets mantêm os nomes usados nos mundos existentes. As árvores de chunks novos rendem toras e caem ao cortar a base. Clique com o cristal de travessia fora de uma estação para ver a direção, a diferença de altura e a distância até a estação carregada mais próxima.

O HUD, os menus e as respostas dos comandos acompanham o idioma do cliente para inglês e português do Brasil. Iniciar uma partida limpa o inventário dos jogadores presentes no mundo. Ao encerrar a partida, os jogadores voltam para o Criativo com suas permissões atuais.

### Diagnóstico de rede

Administradores com a permissão `pvparena.network` podem consultar as duas opções com `/pvprede`.
Ambas começam ativas. O servidor salva as alterações em `mods/PvPArena_PvPArena/network.properties`.

- `/pvprede --ativo=false` desativa as otimizações e mantém a configuração atual dos logs.
- `/pvprede --logs=false` interrompe o registro das métricas.
- `/pvprede --ativo=true --logs=true` reativa ambos.

Nas ilhas, o placar evita reenviar campos inalterados e os marcadores de estações reaproveitam cálculos
do terreno próximo. Quando a conexão de um convidado fica lenta por vários segundos, o servidor limita
temporariamente o envio de terreno novo para ele. O terreno pode aparecer mais devagar. O alcance da
visão e as regras de combate permanecem iguais.

Procure `PvPNet` no log do servidor. Compare `rawMs`, `directMs` e `tickMs` com as taxas em bytes
por segundo de entidades, interações, blocos e recursos. Uma taxa de -1 indica contador indisponível
ou reiniciado. O servidor não consegue medir quando o cliente exibe um evento.

### Compilar

Use JDK 25 e o `HytaleServer.jar` de uma instalação compatível do Hytale. Defina a variável de ambiente `HYTALE_SERVER_JAR` com o caminho desse arquivo e execute:

```sh
./gradlew build
```

No Windows, execute `gradlew.bat build`. O JAR fica em `build/libs/`.

### Desenvolvimento e reúso

O projeto foi desenvolvido com uso extensivo de LLMs na escrita e revisão de código, na documentação e na elaboração de testes. Relatos de bugs, experimentos de jogabilidade e pull requests são bem-vindos.

O código e os assets originais do mod estão sob a [licença MIT](LICENSE). Você pode fazer fork, adaptar código ou ideias para outro mod e redistribuir sua versão, inclusive comercialmente. Preserve os avisos de autoria e licença ao redistribuir código. O mod referencia assets do Hytale presentes no jogo instalado. PvPArena é um projeto independente para Hytale. Veja os [avisos de terceiros](THIRD-PARTY-NOTICES.txt).
