package dev.pvparena.ui;

final class TerrainFieldHelp {
    private TerrainFieldHelp() {}

    static String section(int tab) {
        return switch (tab) {
            case 0 -> "Forma das ilhas, paisagem, fluidos, luz e ponto de partida.";
            case 1 -> "Vegetação, alimentos e suprimentos encontrados na superfície.";
            case 2 -> "Interiores, cavernas, labirintos e exploração vertical.";
            case 3 -> "Edite um minério por vez. Anterior e Próximo passam pelos tipos de veio.";
            case 4 -> "Geração de arenas, guardiões e rodadas de corrida, domínio ou entregas.";
            case 5 -> "Tipos e níveis das mesas de trabalho e tamanho das zonas protegidas.";
            case 6 -> "Aparições, pontuação da fauna e equipamento dos caçadores. Filtrar abre a lista de criaturas.";
            case 7 -> "Recompensas de labirintos, suprimentos iniciais e contratos pessoais.";
            case 8 -> "Distribuição de jogadores e regras de pontuação por equipe.";
            case 9 -> "Quantidade, decisões, ferramentas e ajustes de combate dos competidores artificiais.";
            case 10 -> "Pontuação e condições de vitória. Os efeitos de vida e dano começam em zero.";
            case 11 -> "Rotas entre ilhas, estações de impulso, viagem rápida e sinalização.";
            default -> "";
        };
    }

    static String field(TerrainEditor.Field field) {
        return switch (field.key()) {
            case "ShapeVariation" -> "Valores maiores deixam o contorno das ilhas mais irregular.";
            case "Spacing" -> field.label().contains("veio") ? "Distância média em blocos entre veios do mesmo minério."
                : "Distância-base, em blocos, usada para distribuir as ilhas.";
            case "Frequency" -> "Controla a proporção de locais em que o gerador tenta inserir este elemento.";
            case "MinRadius", "MaxRadius" -> "Limite do raio do elemento em blocos.";
            case "MinSurfaceY", "MaxSurfaceY" -> "Limite de altitude permitido para a superfície das ilhas.";
            case "Layers" -> "Quantidade de estratos de ilhas em diferentes altitudes.";
            case "Thickness" -> "Profundidade em blocos do terreno abaixo da superfície.";
            case "NaturalDistribution" -> "Espalha as ilhas de forma irregular pela seed.";
            case "IslandSupportChance" -> "Chance por ilha de uma coluna rochosa chegar ao fundo. Cavernas, salas e superfícies atravessadas ficam livres.";
            case "MazeSupportChance" -> "Chance por labirinto elevado de pilares em pedra trabalhada até o fundo. Os níveis transitáveis ficam livres.";
            case "MinIslandGap" -> "Distância mínima entre bordas de ilhas que devem ficar separadas.";
            case "BridgeRange" -> "Distância máxima de conexão por ponte. Zero calcula o alcance automaticamente.";
            case "LakeFrequency" -> "Proporção de ilhas aptas que recebem um lago.";
            case "LakeWaterfallChance", "LavaFallChance" -> "Chance de o reservatório gerar também uma queda na borda.";
            case "LavaPoolChance" -> "Proporção de ilhas aptas que recebem lava na superfície.";
            case "BottomWaterLevel" -> "Altura do oceano inferior. -1 escolhe a altura e -2 desativa a água.";
            case "OceanRampChance" -> "Chance de uma ilha apta ter uma rampa de resgate a partir da água.";
            case "OceanRampMaxRise" -> "Desnível que uma rampa de resgate pode vencer.";
            case "LightSpacing", "LightRegionSize" -> "Medida em blocos. Zero desativa este controle de iluminação.";
            case "DarkRegionChance", "BrightRegionChance" -> "Probabilidade desse tipo de iluminação dentro de cada região.";
            case "LightVariants" -> "IDs separados por vírgulas. O gerador alterna entre as luzes da lista.";
            case "RockFrequency" -> "Controla a quantidade de afloramentos de rocha na superfície.";
            case "BridgeWidth" -> "Largura do piso das pontes em blocos.";
            case "ConnectIslands" -> "Cria conexões entre ilhas vizinhas quando existe uma rota de ponte.";
            case "ConnectLayers" -> "Permite pontes entre ilhas de altitudes diferentes.";
            case "NativeWorldStructure" -> "Escolha a distribuição de biomas pela seed. Vazio usa o ambiente e a tonalidade fixos.";
            case "NativeBiomeSurface" -> "Usa também os materiais de piso do bioma escolhido pela WorldStructure.";
            case "Environment" -> "Define névoa e ambiente onde a WorldStructure não fornece um bioma.";
            case "Tint" -> "Cor do terreno em hexadecimal, usada onde o bioma não fornece tonalidade.";
            case "SpawnRadius" -> "Limita a distância entre os pontos iniciais dos jogadores. O jogo prioriza ilhas diferentes.";
            case "RespawnRadius" -> "Limita o renascimento e a entrada tardia a partir do centro dos jogadores vivos.";
            case "TreeFrequency", "FruitBushFrequency" -> "Controla a proporção de locais aptos que recebem essa vegetação.";
            case "TreeSpacing" -> "Espaçamento em blocos entre tentativas de plantar árvores.";
            case "NativeTrees" -> "Usa árvores nativas do Hytale quando seus prefabs estão disponíveis.";
            case "StarterFrequency" -> "Controla a presença de recursos iniciais, como fibras e pedras soltas.";
            case "CaveFrequency" -> "Proporção dos interiores que usam cavernas naturais.";
            case "CaveRoughness" -> "Aumenta as saliências e a irregularidade das paredes das cavernas.";
            case "RoomSpacing" -> "Distância em blocos entre posições candidatas a salas.";
            case "RoomFrequency" -> "Chance de uma posição candidata receber uma sala interna.";
            case "Min", "Max", "Deviation" -> "Controla os limites e a dispersão da medida indicada, em blocos ou andares.";
            case "AdvancedMetals" -> "Inclui minérios avançados e permite oficinas preparadas para progressão superior.";
            case "MazeLootFrequency" -> "Controla quantos pontos de saque aparecem nos labirintos.";
            case "GliderLootChance" -> "Chance de um pote de labirinto oferecer um planador.";
            case "SurfaceMazeFrequency", "MazeOnlyFrequency" -> "Proporção de ilhas aptas a receber este formato de labirinto.";
            case "MazeGalleries" -> "Abre salões dentro dos labirintos para criar espaço de circulação.";
            case "MazeSideLadders" -> "Acrescenta escadas nas laterais dos labirintos.";
            case "MazeLoopChance" -> "Chance de abrir uma passagem adicional entre corredores.";
            case "MazeParkourChance" -> "Chance de gerar um circuito de pulos no telhado do labirinto.";
            case "MazeParkourGlider" -> "Permite que o circuito no telhado premie o jogador com um planador.";
            case "ArenaFrequency", "ArenaUndergroundFrequency" -> "Controla a presença de arenas em locais aptos desse tipo.";
            case "ArenaMinRadius", "ArenaMaxRadius", "ArenaRadiusDeviation" -> "Controla o raio e a variedade do tamanho das arenas.";
            case "Guardians" -> "Permite encontros com guardiões que dividem o saque entre quem causar dano.";
            case "GuardianChance" -> "Chance de uma arena apta receber um guardião.";
            case "GuardianRole" -> "ID da criatura que protege a arena.";
            case "GuardianItem", "GuardianCount" -> "Define o item ou a pilha de saque repartida entre os participantes do combate.";
            case "HoldArena" -> "Inclui rodadas que premiam quem sustenta o domínio da arena.";
            case "ArenaRelay" -> "Inclui rodadas que premiam entregas de suprimentos na arena.";
            case "ObjectivePoints" -> "Pontos de vitória ganhos por um objetivo de domínio ou entrega.";
            case "RelayStages" -> "Quantidade de entregas necessária para vencer a rodada.";
            case "RaceEnabled" -> "Inclui rodadas que classificam os participantes pela proximidade do centro.";
            case "RaceSeconds" -> "Tempo para chegar à arena e disputar o objetivo.";
            case "RaceFirst", "RaceSecond", "RaceThird" -> "Pontuação da posição final na rodada de corrida.";
            case "RaceMinDistanceRatio" -> "Razão necessária entre distâncias para separar os colocados no fim da corrida.";
            case "RaceArenaMaxDistance" -> "Limita a busca de arena a partir do centro dos jogadores. Zero deixa a busca livre.";
            case "RaceFrontEffect", "RaceBackEffect" -> "Aplica o ajuste de combate configurado à metade indicada ao concluir a corrida.";
            case "Vendors" -> "Permite que algumas oficinas recebam mercadores com trocas.";
            case "VendorChance" -> "Chance de uma oficina apta receber um mercador.";
            case "Radius" -> "Raio em blocos da zona da oficina, onde a proteção de combate pode atuar.";
            case "MinDistance" -> "Distância mínima em blocos entre oficinas do mesmo tipo.";
            case "MinTier", "MaxTier" -> "Limita os níveis de melhoria que a mesa pode ter ao ser gerada.";
            case "CreatureDistance" -> "Distância mínima da fauna ao jogador ao surgir. Zero desativa esta proteção.";
            case "CreaturePointsHp" -> "Quantidade de vida da criatura que equivale a um ponto de abate.";
            case "SpawnSeconds" -> "Segundos entre tentativas de gerar fauna perto de cada jogador.";
            case "RegionSize" -> "Tamanho das regiões de fauna em blocos. Zero desativa a divisão em regiões.";
            case "HostileChance" -> "Proporção de regiões com a lista de criaturas hostis.";
            case "HunterChance" -> "Chance adicional de gerar um caçador junto a uma aparição de fauna comum.";
            case "CalmRoles", "HostileRoles" -> "IDs de criaturas que podem nascer nesse tipo de região, separados por vírgulas.";
            case "MinHealth", "MaxHealth" -> "Limita a vida base sorteada para cada caçador.";
            case "MinMeleeDamage", "MaxMeleeDamage", "MinRangedDamage", "MaxRangedDamage" -> "Limita o dano sorteado por ataque da arma indicada.";
            case "MinArmorPieces", "MaxArmorPieces" -> "Limita o total de peças de armadura que um caçador pode vestir.";
            case "DaggerChance" -> "Chance de o caçador preferir adagas. A alternativa é espada.";
            case "ShieldChance" -> "Chance independente de o caçador carregar escudo.";
            case "CombatSpeedChance" -> "Chance de um novo caçador sortear a cadência alterada.";
            case "MinCombatSpeedPercent", "MaxCombatSpeedPercent" -> "Limite do sorteio de cadência, de -80% a +200%. Afeta combate.";
            case "Swords", "Daggers", "Bows", "Shields", "Armor" -> "IDs de equipamentos elegíveis para sorteio. Use vírgulas ou Escolher.";
            case "Hunts" -> "Oferece contratos pessoais de abate de criaturas a quem participa da partida.";
            case "HuntKills" -> "Abates do alvo exigidos por contrato.";
            case "HuntItem", "HuntItemCount" -> "Item ou quantidade recebida ao concluir um contrato. Quantidade zero desativa o item.";
            case "HuntLoot" -> "Acrescenta ao contrato um saque da criatura-alvo quando disponível.";
            case "HuntPoints" -> "Pontos de vitória recebidos ao concluir um contrato.";
            case "StarterTorchChance", "MazeTorchChance", "HookshotChance", "RuneChance", "RuneShardChance",
                "BuildingMaterialChance", "AdvancedMaterialChance", "Chance" -> "Probabilidade de encontrar a recompensa indicada na fonte de saque.";
            case "RuneShardCount", "TorchCount" -> "Número de unidades na pilha quando o saque é sorteado.";
            case "BotCount" -> "Quantidade de NPCs que participam do placar. Zero mantém apenas jogadores humanos.";
            case "BotDifficulty" -> "De 1 a 5. Controla reação, acerto e dano-base dos bots jogadores.";
            case "BotAggression" -> "De 0 a 100. Prioriza adversários em relação à coleta e aos objetivos.";
            case "BotHookshot" -> "Permite atravessar vãos com o gancho que o bot encontrar.";
            case "BotRanged" -> "Permite equipar arco, mirar e consumir flechas.";
            case "BotMining" -> "Permite minerar veios quando o bot tiver uma picareta.";
            case "BotGlider" -> "Permite planejar descidas usando um planador.";
            case "BotBuilding" -> "Permite colocar blocos que o bot carrega para transpor obstáculos.";
            case "HuntersTargetBots" -> "Inclui os bots jogadores entre as presas dos caçadores durante a partida.";
            case "BotHealthPercent", "BotDamagePercent" -> "Modificador permanente entre -90% e +300%. Zero deixa o valor-base.";
            case "BotSpeedPercent" -> "Altera a corrida de -60% a +60% em passos de 20 pontos percentuais.";
            case "BotCombatSpeedPercent" -> "De -80% a +200%. Ajusta reação, recuperação dos ataques e esquivas.";
            case "TeamMode" -> "OFF é individual, AUTO distribui automaticamente e CHOICE permite escolher um time.";
            case "TeamCount" -> "Quantidade de vagas de equipe criadas quando o modo de times está ativo.";
            case "TeamMean" -> "Usa a média dos pontos dos integrantes. Desmarcado, usa a soma.";
            case "TeamArena" -> "INDIVIDUAL premia cada pessoa, BEST a melhor marca do time e SUM o time combinado.";
            case "VictoryMode" -> "KILLS usa abates, RACE usa corrida e COMBINED soma ambos.";
            case "VictoryScore" -> "Meta de pontos necessária para a vitória, sujeita à vantagem exigida pela partida.";
            case "StartingHatchet" -> "Entrega um machado de madeira aos participantes ao entrar na partida.";
            case "StartingWeapons" -> "Entrega armamento básico ao entrar na partida. O padrão é um par de adagas rudimentares.";
            case "IslandHookAnchorChance" -> "Chance por ilha de instalar alvos de Hookshot nos trechos livres da borda.";
            case "StartingSwordAndShield" -> "Troca o par de adagas por uma espada rudimentar e um escudo de madeira quando as armas iniciais estão ativas.";
            case "CountNonPlayerKills" -> "Inclui criaturas elegíveis na pontuação de abates.";
            case "CountNonPlayerDeaths" -> "Registra também as mortes causadas por entidades que não são jogadores.";
            case "SubtractDeaths" -> "Cada morte registrada reduz o total em um ponto.";
            case "EffectsByScore" -> "Calcula bônus e penalidades pelo total, usando as taxas de vida e dano por ponto.";
            case "AllowNegativeScore" -> "Permite que o total exibido e usado nos efeitos fique abaixo de zero. Desmarque para aplicar o piso zero.";
            case "EffectPlayerKills", "EffectEntityKills", "EffectPlayerDeaths", "EffectEntityDeaths" -> "Define quais eventos contam para os efeitos de vida e dano.";
            case "KillHealthPercent", "KillDamagePercent", "DeathHealthPercent", "DeathDamagePercent",
                "ScoreHealthPercent", "ScoreDamagePercent" -> "Variação percentual por evento ou ponto. Zero deixa a taxa neutra.";
            case "LaunchStations" -> "Gera estações que projetam o jogador para o ar e facilitam o uso de planador.";
            case "StationFrequency" -> "Chance de uma ilha apta receber uma estação.";
            case "LaunchUpward", "LaunchForward" -> "Força de lançamento na direção indicada.";
            case "FastTravel" -> "Permite viajar entre estações usando o cristal da partida.";
            case "TransitMapMarkers" -> "Mostra estações e a arena ativa no mapa.";
            case "ArenaMapMarkers", "WorkshopMapMarkers" -> "Mostra no mapa os locais descobertos desse tipo.";
            case "Guideposts" -> "Gera placas que orientam jogadores perto de rotas e pontos importantes.";
            case "HookAnchorChance" -> "Chance de uma ponte receber âncoras compatíveis com o gancho.";
            case "HookAnchorSpacing" -> "Distância em blocos entre duas âncoras de gancho.";
            case "ShortcutChance" -> "Chance de gerar um caminho alternativo de pulos entre ilhas próximas.";
            case "ShortcutGap" -> "Distância máxima de um vão elegível para atalhos.";
            case "TravelRange" -> "Distância máxima em blocos entre a origem e o destino da viagem.";
            case "TravelWait", "TravelCooldown" -> "Tempo em segundos para preparar ou liberar outra viagem.";
            default -> field.label().startsWith("Peso")
                ? "Peso relativo no sorteio de poções. Zero retira esta poção da lista."
                : "ID do bloco usado para construir o elemento indicado. Use Escolher para consultar o catálogo.";
        };
    }
}
