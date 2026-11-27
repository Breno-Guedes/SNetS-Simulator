# REGE no SNetS

Este documento descreve o funcionamento atual do REGE, as estratégias disponíveis e a configuração oficial das simulações Cost239 e NSFNet. Os arquivos de entrada e os CSVs oficiais de resultado ficam nas pastas principais de cada topologia em `simulations/REGE`. As campanhas de validação ficam fora das pastas dos algoritmos, em `simulations/validation/REGE`.

## Algoritmos e cenários

O simulador mantém duas políticas adaptativas independentes:

- **REGE** (`guardBandPolicy=rege`): implementação aprimorada deste projeto, com limiares, avaliação por rota, busca de viabilidade e custo de congestionamento, fragmentação e impacto físico.
- **GBUN** (`guardBandPolicy=gbun`): seleção original baseada somente na utilização espectral agregada de toda a rede. Os limiares originais de cada topologia são divididos por 7 antes de serem usados. Utilização alta seleciona BG menor; utilização baixa seleciona BG maior. O GBUN não aplica a avaliação por rota nem os custos ou a busca de viabilidade específicos do REGE.

Os quatro cenários adaptativos estão em `simulations/REGE/{cost239,nsfnet}` e `simulations/GBUN/{cost239,nsfnet}`. Os quatro cenários fixos ficam separados em `simulations/Fixed_Guard_Band/{cost239_bg1,cost239_bg2,nsfnet_bg1,nsfnet_bg2}`.

| Topologia | REGE | GBUN original |
|---|---|---|
| Cost239 | `simulations/REGE/cost239` | `simulations/GBUN/cost239` |
| NSFNet | `simulations/REGE/nsfnet` | `simulations/GBUN/nsfnet` |

Os cenários de banda fixa estão em:

- `simulations/Fixed_Guard_Band/cost239_bg1`
- `simulations/Fixed_Guard_Band/cost239_bg2`
- `simulations/Fixed_Guard_Band/nsfnet_bg1`
- `simulations/Fixed_Guard_Band/nsfnet_bg2`

### Executar os cenários adaptativos

```powershell
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\cost239
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\nsfnet
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\GBUN\cost239
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\GBUN\nsfnet
```

Os quatro diretórios adaptativos usam arquivos próprios `simulation` e `others`. Os cenários fixos usam `guardBandPolicy=fixed`.

Para executar os cenários GBUN, use `run-GBUN-Cost239.ps1` e `run-GBUN-NSFNet.ps1`. O script `run-all-GBUN.ps1` executa ambos.

## Funcionamento atual

O REGE (Routing, Evaluation and Guard-band Enhancement) atua em três etapas integradas: roteamento das rotas candidatas, seleção adaptativa da largura da banda de guarda e avaliação da viabilidade/custo de cada combinação rota-banda-espectro.

Na configuração oficial atual, a escolha usa a utilização dos enlaces da rota candidata. A utilização considera slots de dados e slots de guarda já reservados, agregados entre os cores de cada enlace. Para cada rota, o seletor combina a média de utilização dos enlaces com o maior valor da rota:

```text
utilização_decisão = (1 - guardBandHotspotWeight) * média_da_rota
                   + guardBandHotspotWeight * máximo_da_rota
```

O peso oficial do maior enlace é `0.25`. Assim, a decisão reflete a condição geral do caminho e também reage a um enlace congestionado.

Os limiares são frações entre 0 e 1, armazenadas exclusivamente em `others` de cada simulação. Eles não ficam duplicados como valores ativos na classe Java.

Os sete limiares são estritamente decrescentes e mapeiam a utilização para GB1 a GB7. Se nenhum for atingido, a escolha é GB8. Portanto, utilização maior tende a selecionar uma banda menor, preservando espectro; baixa utilização tende a selecionar banda maior.

`guardBandHysteresis=0.05` aplica uma pequena faixa morta quando a decisão muda apenas uma classe, reduzindo oscilações próximas aos limiares.

Na estratégia ativa, o RMLSA consulta a banda preferida para cada rota entre as três rotas candidatas (K=3). A viabilidade do candidato continua dependendo dos mecanismos de alocação existentes, incluindo disponibilidade contígua de espectro e as verificações de QoT/crosstalk do simulador.

Quando a combinação rota/banda preferida não pode ser estabelecida, o fluxo pode tentar bandas maiores. Entre candidatos viáveis, a política de rota ativa usa custo de congestionamento e fragmentação.

O REGE não substitui FirstFit nem os mecanismos físicos de admissão.

## Estratégias implementadas

As opções abaixo são selecionadas por `guardBandStrategy` e `guardBandRouteStrategy` em `others`:

| Configuração | Comportamento | Situação |
|---|---|---|
| `guardBandStrategy=thresholds` | Seleciona a classe diretamente pelos limiares. É a política legada, sem a busca de viabilidade da estratégia nova. | Disponível para comparação. |
| `guardBandStrategy=minimum-feasible` | Começa em `guardBandMinimum` e procura a menor banda que permite estabelecer o circuito. Não usa a tabela de limiares para definir a banda inicial. | Implementada; usada em campanhas de comparação. |
| `guardBandStrategy=threshold-guided-feasible` | Usa os limiares para definir a banda preferida e combina essa preferência com a busca de uma banda viável. | **Ativa nas simulações oficiais.** |
| `guardBandRouteStrategy=lowest-spectrum` | Critério de rota anterior, que prioriza o candidato segundo o critério de espectro existente. | Disponível para comparação. |
| `guardBandRouteStrategy=congestion-fragmentation` | Pontua as rotas candidatas considerando congestionamento projetado, fragmentação residual e impacto físico previsto; os pesos são configuráveis. | **Ativa nas simulações oficiais.** |

A busca adaptativa de rotas também está implementada: com `guardBandAdaptiveRoutes=true`, o RMLSA pode expandir o conjunto de K=3 para K=5 e K=7 antes de aumentar a banda.

Ela foi mantida para experimentação, mas está desligada na configuração oficial (`false`): a comparação pareada registrada em `validation` apresentou bloqueio maior em carga alta. A configuração oficial mantém K=3.

### Impacto físico no custo da rota

A estratégia de custo de rota agora combina três componentes, sem mudar FirstFit, a reserva de slots, a prioridade da menor banda viável ou a quantidade oficial de rotas (K=3):

1. Congestionamento projetado depois da admissão.
2. Fragmentação residual projetada no core selecionado.
3. Impacto físico previsto nos circuitos ativos e na margem do novo circuito.

O componente físico reúne:

- A perda média estimada de SNR em circuitos ativos no mesmo core.
- O aumento médio estimado de crosstalk em cores adjacentes.
- A margem QoT do candidato.
- Sua margem para o limite de crosstalk.

Cada parcela é normalizada para uma escala de custo entre 0 e 1.

A estimativa é feita antes da reserva e restaura os valores de SNR/QoT dos circuitos ativos; o cálculo de crosstalk também é somente leitura. Rotas que deixam menos margem ou causam mais degradação recebem custo maior.

Nas configurações oficiais, os pesos são:

| Parâmetro | Valor |
|---|---:|
| `guardBandCongestionWeight` | 0.5 |
| `guardBandFragmentationWeight` | 0.5 |
| `guardBandPhysicalImpactWeight` | 0.25 |
| `guardBandHotspotWeight` | 0.25 |

Os pesos são normalizados pela soma: congestionamento e fragmentação ficam com 40% cada, e impacto físico com 20%.

Esse valor é uma nova hipótese experimental e ainda precisa ser validado em campanha pareada; não representa garantia de redução do bloqueio. O peso de hotspot continua `guardBandHotspotWeight=0.25`.

O critério só desempata candidatos que já passaram pelos filtros de espectro, QoT e crosstalk, respeitando primeiro a banda preferida e o menor número de incrementos de banda.

Assim, ele complementa a política `threshold-guided-feasible` e o custo de congestionamento/fragmentação; não os substitui.

### Limite da interpretação de "banda viável"

A viabilidade é avaliada pelo fluxo RMLSA e pelos mecanismos do simulador. O valor de guarda escolhido pelo REGE é usado na reserva/liberação dos slots.

Algumas equações físicas, porém, ainda podem obter a guarda associada à modulação. Assim, a busca não deve ser interpretada como uma prova isolada de margem de QoT para cada GB individual.

A admissão final preserva as verificações de QoT e crosstalk já existentes.

## Configuração oficial das simulações

Os parâmetros foram conferidos nos arquivos ativos `simulation`, `others`, `network`, `traffic` e `physicalLayer` de cada pasta.

Cost239 e NSFNet usam a mesma configuração de campanha e as mesmas políticas; limiares e topologias são específicos.

| Parâmetro | Cost239 | NSFNet |
|---|---:|---:|
| Solicitações por ponto de carga | 100.000 | 100.000 |
| Pontos de carga | 10 | 10 |
| Réplicas por ponto | 5 | 5 |
| Threads | 5 | 5 |
| Nós | 11 | 14 |
| Enlaces direcionados | 52 | 44 |
| Slots por enlace | 320 | 320 |
| Cores por enlace | 7 | 7 |
| Roteamento | `djk` | `djk` |
| Atribuição de espectro | `firstfit` | `firstfit` |
| RMLSA integrado | `completesharing` | `completesharing` |
| Seleção de modulação | `modulationbyqot` | `modulationbyqot` |
| Política GB | `threshold-guided-feasible` | `threshold-guided-feasible` |
| Estratégia de rota | `congestion-fragmentation` | `congestion-fragmentation` |
| Busca adaptativa de K | Desativada; K=3 | Desativada; K=3 |
| Faixa de banda de guarda | GB1 a GB8 | GB1 a GB8 |
| Peso de congestionamento/fragmentação | 0.5 / 0.5 | 0.5 / 0.5 |
| Referência de calibração dos limiares | Fixa 2, por rota | Fixa 2, por rota |

Nas duas topologias, a camada física está configurada com QoT e QoT para outros circuitos ativos, ASE e NLI habilitados.

A rede usa sete cores por enlace; a banda base declarada no arquivo `network` é 1, enquanto o REGE escolhe por solicitação entre GB1 e GB8.

### Limiares de utilização

As fronteiras abaixo resultam da divisão por 7 dos limiares fornecidos para cada topologia:

| Classe | Cost239 | NSFNet |
|---:|---:|---:|
| GB1 | 0.05 | 0.07 |
| GB2 | 0.04285714285714286 | 0.06 |
| GB3 | 0.03571428571428571 | 0.05 |
| GB4 | 0.02857142857142857 | 0.04 |
| GB5 | 0.02142857142857143 | 0.03 |
| GB6 | 0.014285714285714285 | 0.02 |
| GB7 | 0.007142857142857143 | 0.01 |
| GB8 | Abaixo do limiar de GB7 | Abaixo do limiar de GB7 |

Os valores originais foram fornecidos separadamente por topologia e divididos por 7 para esta configuração do REGE. Não copie os limiares de uma topologia para a outra.

A identificação `loadPointsStatus=VISUAL_ESTIMATE_ONLY` registra que os pontos de carga foram estimados visualmente a partir da referência experimental; os índices dos pontos de carga não devem ser apresentados como Erlangs físicos medidos.

### Métricas e diagnósticos

As métricas ativas são:

- `BlockingProbability`;
- `BandwidthBlockingProbability`;
- `SpectrumUtilization`;
- `RelativeFragmentation`.

As estatísticas de banda de guarda são exportadas em `*_GuardBandStatistics.csv`. Elas ajudam a verificar a quantidade de decisões por classe e a utilização observada na decisão.

A probabilidade de bloqueio é a métrica primária de aceitação; utilização e fragmentação ajudam a explicar o custo espectral e a condição da rede. A comparação deve usar também bloqueio por largura de banda e as mesmas cargas/réplicas.

Os CSVs de probabilidade de bloqueio também passam a separar duas situações que antes eram agrupadas em `other`:

- `Blocking probability by no feasible spectrum`: indica que a busca não encontrou faixa de espectro viável nos candidatos.
- `Blocking probability by spectrum reservation mismatch`: indica que um candidato selecionado falhou na checagem final de reserva.

Essas linhas são diagnósticos adicionais, não mudam a decisão de admissão.

Os CSVs já existentes não são retroativamente alterados; as novas linhas aparecem após uma nova execução.

## Organização das simulações

Os cenários adaptativos REGE e GBUN ficam em suas próprias pastas. As simulações de BG fixa e as campanhas de validação são áreas independentes:

```text
simulations/
├── REGE/
│   ├── cost239/
│   └── nsfnet/
├── GBUN/
│   ├── cost239/
│   └── nsfnet/
├── Fixed_Guard_Band/
│   ├── cost239_bg1/
│   ├── cost239_bg2/
│   ├── nsfnet_bg1/
│   └── nsfnet_bg2/
└── validation/
    └── REGE/
        ├── README.md
        └── campaigns/
```

Os CSVs oficiais do REGE permanecem nas pastas `simulations/REGE/cost239` e `simulations/REGE/nsfnet`.

As campanhas em `simulations/validation/REGE` são experimentos auxiliares e não substituem esses resultados.

### Comparações mantidas em `simulations/validation/REGE/campaigns`

As campanhas são organizadas por estratégia e guardam entradas/saídas isoladas por topologia. No estado atual há:

| Campanha | Comparação/finalidade |
|---|---|
| `fixed1_route` | Referência de guarda fixa GB1, medida por rota. |
| `fixed2_route` | Referência de guarda fixa GB2, medida por rota; usada na calibração ativa. |
| `minimum_feasible` | Estratégia de menor banda viável original (GB1 a GB8). |
| `minimum_feasible_vs_fixed1` | Menor banda viável versus referência fixa GB1. |
| `minimum_feasible_vs_fixed2` | Menor banda viável versus referência fixa GB2. |
| `minimum_feasible_congestion_fragmentation` | Menor banda viável com seleção de rota por congestionamento/fragmentação. |
| `minimum_feasible_congestion_fragmentation_vs_previous` | Compara o custo de rota com a regra de rota anterior. |
| `threshold_guided_feasible_congestion_fragmentation` | Combinação de limiares, busca de viabilidade e custo de rota; K=3. |
| `threshold_guided_feasible_vs_previous` | Compara a combinação guiada por limiares com a implementação anterior. |
| `threshold_guided_feasible_adaptive_k_congestion_fragmentation` | Teste experimental que expande K de 3 para 5 e 7. |
| `threshold_guided_adaptive_k_vs_fixed_k` | Comparação pareada da expansão de K com K fixo em 3. |
| `physical_impact_route_cost_comparison` | Comparação pareada oficial-size da pontuação física desligada (peso 0) e ligada (peso 0.25), para Cost239 e NSFNet. |

Os arquivos `calibration_*_fixed1_fixed2.json` registram propostas de calibração independentes para cada topologia e referência fixa.

As comparações devem ser lidas como experimentos controlados: compare os mesmos pontos de carga, réplicas, tráfego e topologia.

Uma alternativa só deve passar a ser oficial após avaliar todas as métricas e atualizar deliberadamente a configuração e os resultados nas pastas principais.

As campanhas já listadas são baselines anteriores à inclusão do custo de impacto físico (`guardBandPhysicalImpactWeight=0.25`). Elas continuam úteis para as comparações incrementais anteriores, mas ainda não medem o efeito dessa nova estratégia.

Os CSVs oficiais também são resultados anteriores a essa mudança e precisam ser regenerados antes de concluir se houve redução do bloqueio.

O inventário e a finalidade de cada campanha também estão descritos em [`simulations/validation/REGE/README.md`](../../simulations/validation/REGE/README.md).

## Como executar

Na raiz do projeto SNetS, execute uma topologia por vez:

```powershell
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\cost239
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\REGE\nsfnet
```

Para rodar uma campanha isolada de validação, passe o caminho da respectiva pasta em `simulations/validation/REGE/campaigns`, por exemplo:

```powershell
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar simulations\validation\REGE\campaigns\threshold_guided_feasible_congestion_fragmentation\cost239
```

Uma execução oficial grava/sobrescreve os CSVs de resultado na pasta da topologia usada. Preserve ou copie uma execução anterior antes de reutilizar o mesmo destino se precisar manter o histórico.
