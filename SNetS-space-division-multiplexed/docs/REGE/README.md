# REGE no SNetS

Este documento descreve o funcionamento atual do REGE, as estratÃ©gias disponÃ­veis e a configuraÃ§Ã£o oficial das simulaÃ§Ãµes Cost239 e NSFNet. Os arquivos de entrada e os CSVs oficiais de resultado ficam nas pastas principais de cada topologia em `simulations/REGE`. As campanhas de validaÃ§Ã£o ficam fora das pastas dos algoritmos, em `simulations/validation/REGE`.

## Algoritmos e cenÃ¡rios

O simulador mantÃ©m duas polÃ­ticas adaptativas independentes:

- **REGE** (`guardBandPolicy=rege`): implementaÃ§Ã£o aprimorada deste projeto, com limiares, avaliaÃ§Ã£o por rota, busca de viabilidade e custo de congestionamento, fragmentaÃ§Ã£o e impacto fÃ­sico.
- **GBUN** (`guardBandPolicy=gbun`): seleÃ§Ã£o original baseada somente na utilizaÃ§Ã£o espectral agregada de toda a rede. Os limiares originais de cada topologia sÃ£o divididos por 7 antes de serem usados. UtilizaÃ§Ã£o alta seleciona BG menor; utilizaÃ§Ã£o baixa seleciona BG maior. O GBUN nÃ£o aplica a avaliaÃ§Ã£o por rota nem os custos ou busca de viabilidade especÃ­ficos do REGE.

Os quatro cenÃ¡rios adaptativos estÃ£o em `simulations/REGE/{cost239,nsfnet}` e `simulations/GBUN/{cost239,nsfnet}`. Os quatro cenÃ¡rios fixos ficam separados em `simulations/Fixed_Guard_Band/{cost239_bg1,cost239_bg2,nsfnet_bg1,nsfnet_bg2}`.

| Topologia | REGE | GBUN original |
|---|---|---|
| Cost239 | `simulations/REGE/cost239` | `simulations/GBUN/cost239` |
| NSFNet | `simulations/REGE/nsfnet` | `simulations/GBUN/nsfnet` |

Os cenÃ¡rios de banda fixa estÃ£o em `simulations/Fixed_Guard_Band/cost239_bg1`, `cost239_bg2`, `nsfnet_bg1` e `nsfnet_bg2`.

### Executar os cenÃ¡rios adaptativos

```text
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\cost239
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\nsfnet
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\GBUN\cost239
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\GBUN\nsfnet
```

Os quatro diretÃ³rios adaptativos usam arquivos prÃ³prios `simulation` e `others`. Os cenÃ¡rios fixos usam `guardBandPolicy=fixed`.

Para executar os cenÃ¡rios GBUN, use `run-GBUN-Cost239.ps1` e `run-GBUN-NSFNet.ps1`; `run-all-GBUN.ps1` executa ambos.


## Funcionamento atual

O REGE (Routing, Evaluation and Guard-band Enhancement) atua em trÃªs etapas integradas: roteamento das rotas candidatas, seleÃ§Ã£o adaptativa da largura da banda de guarda e avaliaÃ§Ã£o da viabilidade/custo de cada combinaÃ§Ã£o rota-banda-espectro. Na configuraÃ§Ã£o oficial atual, a escolha usa a utilizaÃ§Ã£o dos enlaces da rota candidata. A utilizaÃ§Ã£o considera slots de dados e slots de guarda jÃ¡ reservados, agregados entre os cores de cada enlace. Para cada rota, o seletor combina a mÃ©dia de utilizaÃ§Ã£o dos enlaces com o maior valor da rota:

```text
utilizaÃ§Ã£o_decisÃ£o = (1 - guardBandHotspotWeight) * mÃ©dia_da_rota
                    + guardBandHotspotWeight * mÃ¡ximo_da_rota
```

O peso oficial do maior enlace Ã© `0.25`. Assim, a decisÃ£o reflete a condiÃ§Ã£o geral do caminho e tambÃ©m reage a um enlace congestionado. Os limiares sÃ£o fraÃ§Ãµes entre 0 e 1, armazenadas exclusivamente em `others` de cada simulaÃ§Ã£o. Eles nÃ£o ficam duplicados como valores ativos na classe Java.

Os sete limiares sÃ£o estritamente decrescentes e mapeiam a utilizaÃ§Ã£o para GB1 a GB7. Se nenhum for atingido, a escolha Ã© GB8. Portanto, utilizaÃ§Ã£o maior tende a selecionar uma banda menor, preservando espectro; baixa utilizaÃ§Ã£o tende a selecionar banda maior. `guardBandHysteresis=0.05` aplica uma pequena faixa morta quando a decisÃ£o muda apenas uma classe, reduzindo oscilaÃ§Ãµes prÃ³ximas aos limiares.

Na estratÃ©gia ativa, o RMLSA consulta a banda preferida para cada rota entre as trÃªs rotas candidatas (K=3). A viabilidade do candidato continua dependendo dos mecanismos de alocaÃ§Ã£o existentes, incluindo disponibilidade contÃ­gua de espectro e as verificaÃ§Ãµes de QoT/crosstalk do simulador. Quando a combinaÃ§Ã£o rota/banda preferida nÃ£o pode ser estabelecida, o fluxo pode tentar bandas maiores. Entre candidatos viÃ¡veis, a polÃ­tica de rota ativa usa custo de congestionamento e fragmentaÃ§Ã£o. O REGE nÃ£o substitui FirstFit nem os mecanismos fÃ­sicos de admissÃ£o.

## EstratÃ©gias implementadas

As opÃ§Ãµes abaixo sÃ£o selecionadas por `guardBandStrategy` e `guardBandRouteStrategy` em `others`:

| ConfiguraÃ§Ã£o | Comportamento | SituaÃ§Ã£o |
|---|---|---|
| `guardBandStrategy=thresholds` | Seleciona a classe diretamente pelos limiares. Ã‰ a polÃ­tica legada, sem a busca de viabilidade da estratÃ©gia nova. | DisponÃ­vel para comparaÃ§Ã£o. |
| `guardBandStrategy=minimum-feasible` | ComeÃ§a em `guardBandMinimum` e procura a menor banda que permite estabelecer o circuito. NÃ£o usa a tabela de limiares para definir a banda inicial. | Implementada; usada em campanhas de comparaÃ§Ã£o. |
| `guardBandStrategy=threshold-guided-feasible` | Usa os limiares para definir a banda preferida e combina essa preferÃªncia com a busca de uma banda viÃ¡vel. | **Ativa nas simulaÃ§Ãµes oficiais.** |
| `guardBandRouteStrategy=lowest-spectrum` | CritÃ©rio de rota anterior, que prioriza o candidato segundo o critÃ©rio de espectro existente. | DisponÃ­vel para comparaÃ§Ã£o. |
| `guardBandRouteStrategy=congestion-fragmentation` | Pontua as rotas candidatas considerando congestionamento projetado, fragmentaÃ§Ã£o residual e impacto fÃ­sico previsto; os pesos sÃ£o configurÃ¡veis. | **Ativa nas simulaÃ§Ãµes oficiais.** |

A busca adaptativa de rotas tambÃ©m estÃ¡ implementada: com `guardBandAdaptiveRoutes=true`, o RMLSA pode expandir o conjunto de K=3 para K=5 e K=7 antes de aumentar a banda. Ela foi mantida para experimentaÃ§Ã£o, mas estÃ¡ desligada na configuraÃ§Ã£o oficial (`false`): a comparaÃ§Ã£o pareada registrada em `validation` apresentou bloqueio maior em carga alta. A configuraÃ§Ã£o oficial mantÃ©m K=3.

### Impacto fÃ­sico no custo da rota

A estratÃ©gia de custo de rota agora combina trÃªs componentes, sem mudar FirstFit, a reserva de slots, a prioridade da menor banda viÃ¡vel ou a quantidade oficial de rotas (K=3):

1. congestionamento projetado depois da admissÃ£o;
2. fragmentaÃ§Ã£o residual projetada no core selecionado;
3. impacto fÃ­sico previsto nos circuitos ativos e na margem do novo circuito.

O componente fÃ­sico reÃºne a perda mÃ©dia estimada de SNR em circuitos ativos no mesmo core, o aumento mÃ©dio estimado de crosstalk em cores adjacentes, a margem QoT do candidato e sua margem para o limite de crosstalk. Cada parcela Ã© normalizada para uma escala de custo entre 0 e 1. A estimativa Ã© feita antes da reserva e restaura os valores de SNR/QoT dos circuitos ativos; o cÃ¡lculo de crosstalk tambÃ©m Ã© somente leitura. Rotas que deixam menos margem ou causam mais degradaÃ§Ã£o recebem custo maior.

Nas configuraÃ§Ãµes oficiais, `guardBandCongestionWeight=0.5`, `guardBandFragmentationWeight=0.5` e `guardBandPhysicalImpactWeight=0.25`. Os pesos sÃ£o normalizados pela soma: congestionamento e fragmentaÃ§Ã£o ficam com 40% cada, e impacto fÃ­sico com 20%. Esse valor Ã© uma nova hipÃ³tese experimental e ainda precisa ser validado em campanha pareada; nÃ£o representa garantia de reduÃ§Ã£o do bloqueio. O peso de hotspot continua `guardBandHotspotWeight=0.25`.

O critÃ©rio sÃ³ desempata candidatos que jÃ¡ passaram pelos filtros de espectro, QoT e crosstalk, respeitando primeiro a banda preferida e o menor nÃºmero de incrementos de banda. Assim, ele complementa a polÃ­tica `threshold-guided-feasible` e o custo congestionamento/fragmentaÃ§Ã£o; nÃ£o os substitui.

### Limite da interpretaÃ§Ã£o de â€œbanda viÃ¡velâ€

A viabilidade Ã© avaliada pelo fluxo RMLSA e pelos mecanismos do simulador. O valor de guarda escolhido pelo REGE Ã© usado na reserva/liberaÃ§Ã£o dos slots. Algumas equaÃ§Ãµes fÃ­sicas, porÃ©m, ainda podem obter a guarda associada Ã  modulaÃ§Ã£o. Assim, a busca nÃ£o deve ser interpretada como uma prova isolada de margem de QoT para cada GB individual. A admissÃ£o final preserva as verificaÃ§Ãµes de QoT e crosstalk jÃ¡ existentes.

## ConfiguraÃ§Ã£o oficial das simulaÃ§Ãµes

Os parÃ¢metros foram conferidos nos arquivos ativos `simulation`, `others`, `network`, `traffic` e `physicalLayer` de cada pasta. Cost239 e NSFNet usam a mesma configuraÃ§Ã£o de campanha e as mesmas polÃ­ticas; limiares e topologias sÃ£o especÃ­ficos.

| ParÃ¢metro | Cost239 | NSFNet |
|---|---:|---:|
| SolicitaÃ§Ãµes por ponto de carga | 100.000 | 100.000 |
| Pontos de carga | 10 | 10 |
| RÃ©plicas por ponto | 5 | 5 |
| Threads | 5 | 5 |
| NÃ³s | 11 | 14 |
| Enlaces direcionados | 52 | 44 |
| Slots por enlace | 320 | 320 |
| Cores por enlace | 7 | 7 |
| Roteamento | `djk` | `djk` |
| AtribuiÃ§Ã£o de espectro | `firstfit` | `firstfit` |
| RMLSA integrado | `completesharing` | `completesharing` |
| SeleÃ§Ã£o de modulaÃ§Ã£o | `modulationbyqot` | `modulationbyqot` |
| PolÃ­tica GB | `threshold-guided-feasible` | `threshold-guided-feasible` |
| EstratÃ©gia de rota | `congestion-fragmentation` | `congestion-fragmentation` |
| Busca adaptativa de K | desativada; K=3 | desativada; K=3 |
| Faixa de banda de guarda | GB1 a GB8 | GB1 a GB8 |
| Peso de congestionamento / fragmentaÃ§Ã£o | 0,5 / 0,5 | 0,5 / 0,5 |
| ReferÃªncia de calibraÃ§Ã£o dos limiares | fixa 2, por rota | fixa 2, por rota |

Nas duas topologias, a camada fÃ­sica estÃ¡ configurada com QoT e QoT para outros circuitos ativos, ASE e NLI habilitados. A rede usa sete cores por enlace; a banda base declarada no arquivo `network` Ã© 1, enquanto o REGE escolhe por solicitaÃ§Ã£o entre GB1 e GB8.

As fronteiras abaixo resultam da divisÃ£o por 7 dos limiares fornecidos para cada topologia:

| Classe | Cost239 | NSFNet |
|---:|---:|---:|
| GB1 | 0,05 | 0,07 |
| GB2 | 0,04285714285714286 | 0,06 |
| GB3 | 0,03571428571428571 | 0,05 |
| GB4 | 0,02857142857142857 | 0,04 |
| GB5 | 0,02142857142857143 | 0,03 |
| GB6 | 0,014285714285714285 | 0,02 |
| GB7 | 0,007142857142857143 | 0,01 |
| GB8 | abaixo do limiar de GB7 | abaixo do limiar de GB7 |

Os valores originais foram fornecidos separadamente por topologia e divididos por 7 para esta configuraÃ§Ã£o do REGE. NÃ£o copie os limiares de uma topologia para a outra. A identificaÃ§Ã£o `loadPointsStatus=VISUAL_ESTIMATE_ONLY` registra que os pontos de carga foram estimados visualmente a partir da referÃªncia experimental; os Ã­ndices dos pontos de carga nÃ£o devem ser apresentados como Erlangs fÃ­sicos medidos.

As mÃ©tricas ativas sÃ£o:

- `BlockingProbability`;
- `BandwidthBlockingProbability`;
- `SpectrumUtilization`;
- `RelativeFragmentation`.

As estatÃ­sticas de banda de guarda sÃ£o exportadas em `*_GuardBandStatistics.csv`. Elas ajudam a verificar a quantidade de decisÃµes por classe e a utilizaÃ§Ã£o observada na decisÃ£o. A probabilidade de bloqueio Ã© a mÃ©trica primÃ¡ria de aceitaÃ§Ã£o; utilizaÃ§Ã£o e fragmentaÃ§Ã£o ajudam a explicar o custo espectral e a condiÃ§Ã£o da rede. A comparaÃ§Ã£o deve usar tambÃ©m bloqueio por largura de banda e as mesmas cargas/rÃ©plicas.

Os CSVs de probabilidade de bloqueio tambÃ©m passam a separar duas situaÃ§Ãµes que antes eram agrupadas em `other`: `Blocking probability by no feasible spectrum` indica que a busca nÃ£o encontrou faixa de espectro viÃ¡vel nos candidatos; `Blocking probability by spectrum reservation mismatch` indica que um candidato selecionado falhou na checagem final de reserva. Essas linhas sÃ£o diagnÃ³sticos adicionais, nÃ£o mudam a decisÃ£o de admissÃ£o. Os CSVs jÃ¡ existentes nÃ£o sÃ£o retroativamente alterados; as novas linhas aparecem apÃ³s uma nova execuÃ§Ã£o.

## OrganizaÃ§Ã£o das simulaÃ§Ãµes

Os cenÃ¡rios adaptativos REGE e GBUN ficam em suas prÃ³prias pastas. As simulaÃ§Ãµes de BG fixa e as campanhas de validaÃ§Ã£o sÃ£o Ã¡reas independentes:

```text
simulations/
â”œâ”€â”€ REGE/{cost239,nsfnet}
â”œâ”€â”€ GBUN/{cost239,nsfnet}
â”œâ”€â”€ Fixed_Guard_Band/{cost239_bg1,cost239_bg2,nsfnet_bg1,nsfnet_bg2}
â””â”€â”€ validation/REGE/{README.md,campaigns}
```

Os CSVs oficiais do REGE permanecem nas pastas `simulations/REGE/cost239` e `simulations/REGE/nsfnet`. As campanhas em `simulations/validation/REGE` sÃ£o experimentos auxiliares e nÃ£o substituem esses resultados.
### ComparaÃ§Ãµes mantidas em `simulations/validation/REGE/campaigns`

As campanhas sÃ£o organizadas por estratÃ©gia e guardam entradas/saÃ­das isoladas por topologia. No estado atual hÃ¡:

| Campanha | ComparaÃ§Ã£o / finalidade |
|---|---|
| `fixed1_route` | ReferÃªncia de guarda fixa GB1, medida por rota. |
| `fixed2_route` | ReferÃªncia de guarda fixa GB2, medida por rota; usada na calibraÃ§Ã£o ativa. |
| `minimum_feasible` | EstratÃ©gia de menor banda viÃ¡vel original (GB1 a GB8). |
| `minimum_feasible_vs_fixed1` | Menor banda viÃ¡vel versus referÃªncia fixa GB1. |
| `minimum_feasible_vs_fixed2` | Menor banda viÃ¡vel versus referÃªncia fixa GB2. |
| `minimum_feasible_congestion_fragmentation` | Menor banda viÃ¡vel com seleÃ§Ã£o de rota por congestionamento/fragmentaÃ§Ã£o. |
| `minimum_feasible_congestion_fragmentation_vs_previous` | Compara o custo de rota com a regra de rota anterior. |
| `threshold_guided_feasible_congestion_fragmentation` | CombinaÃ§Ã£o de limiares, busca de viabilidade e custo de rota; K=3. |
| `threshold_guided_feasible_vs_previous` | Compara a combinaÃ§Ã£o guiada por limiares com a implementaÃ§Ã£o anterior. |
| `threshold_guided_feasible_adaptive_k_congestion_fragmentation` | Teste experimental que expande K de 3 para 5 e 7. |
| `threshold_guided_adaptive_k_vs_fixed_k` | ComparaÃ§Ã£o pareada da expansÃ£o de K com K fixo em 3. |
| `physical_impact_route_cost_comparison` | ComparaÃ§Ã£o pareada oficial-size da pontuaÃ§Ã£o fÃ­sica desligada (peso 0) e ligada (peso 0,25), para Cost239 e NSFNet. |

Os arquivos `calibration_*_fixed1_fixed2.json` registram propostas de calibraÃ§Ã£o independentes para cada topologia e referÃªncia fixa. As comparaÃ§Ãµes devem ser lidas como experimentos controlados: compare os mesmos pontos de carga, rÃ©plicas, trÃ¡fego e topologia. Uma alternativa sÃ³ deve passar a ser oficial apÃ³s avaliar todas as mÃ©tricas e atualizar deliberadamente a configuraÃ§Ã£o e os resultados nas pastas principais.

As campanhas jÃ¡ listadas sÃ£o baselines anteriores Ã  inclusÃ£o do custo de impacto fÃ­sico (`guardBandPhysicalImpactWeight=0.25`). Elas continuam Ãºteis para as comparaÃ§Ãµes incrementais anteriores, mas ainda nÃ£o medem o efeito dessa nova estratÃ©gia. Os CSVs oficiais tambÃ©m sÃ£o resultados anteriores a essa mudanÃ§a e precisam ser regenerados antes de concluir se houve reduÃ§Ã£o do bloqueio.

O inventÃ¡rio e a finalidade de cada campanha tambÃ©m estÃ£o descritos em [`simulations/validation/REGE/README.md`](../../simulations/validation/REGE/README.md).

## Como executar

Na raiz do projeto SNetS, execute uma topologia por vez:

```powershell
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\cost239
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\nsfnet
```

Para rodar uma campanha isolada de validaÃ§Ã£o, passe o caminho da respectiva pasta em `simulations/validation/REGE/campaigns`, por exemplo:

```powershell
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\validation\REGE\campaigns\threshold_guided_feasible_congestion_fragmentation\cost239
```

Uma execuÃ§Ã£o oficial grava/sobrescreve os CSVs de resultado na pasta da topologia usada; preserve ou copie uma execuÃ§Ã£o anterior antes de reutilizar o mesmo destino se precisar manter o histÃ³rico.


