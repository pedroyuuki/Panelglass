# Biblioteca de sites: progresso de leitura, pastas, favoritos e modelo por site

Data: 2026-12-03 · Branch: `feature/biblioteca-sites` · Fork pessoal (pedroyuuki/Panelglass)

## Intenção

O dono usa cada site salvo como **uma obra**: adiciona o link de uma obra que está lendo e quer voltar
exatamente onde parou, sempre. A tela de Sites vira uma **biblioteca de obras**: organizada em pastas
(por tópico/estilo), com favoritos numa aba própria, e cada obra com seu próprio idioma e modelo de
tradução. Abrir uma obra tem de ser um toque, sem popup no caminho.

## Objetivos

1. **Modelo por site.** Ao adicionar (e ao configurar) um site, escolher motor e modelo de tradução só
   para ele. Padrão de um site novo = o que está nas preferências do app (segue as preferências enquanto
   não for mudado).
2. **Abrir direto.** Tocar no site abre o leitor direto, sem o popup "Ler em". O popup sai; uma
   **engrenagem no canto direito do card** abre a configuração do site.
3. **Progresso persistente.** O app guarda, por site, a última página (URL) e a posição de rolagem, e
   ao abrir o site volta para lá, inclusive depois de fechar o app.
4. **Pastas.** Pastas de um nível; cada site fica em no máximo uma pasta. **Segurar e arrastar** o
   site sobre uma pasta move o site para ela (o segurar deixa de abrir a configuração).
5. **Favoritos.** O "fixar" vira "favoritar" (⭐ no card). Nova aba **Favoritos** na barra de baixo,
   logo à direita de Sites.

## Não-objetivos

- Arquitetura híbrida do ChatGPT (baixar a imagem original, fila com prioridade, traduzir páginas à
  frente). **Adiada.** Motivo: contraria um princípio declarado do app (`docs/ARCHITECTURE.md:27`,
  "never scrapes or downloads comic image files": canvas, blob, tiles embaralhados), não há caminho para
  obter os bytes da imagem (ponte JS só leitura com teto de 1 MB, NFR-6 sem interfaces JS, download por
  fora perde cookies/referer), e o gargalo real é o modelo (LLM local: 1 imagem por vez, 4–18 s por 4
  balões), não a captura.
- Reordenar sites ou pastas arrastando (a ordem continua `sortOrder`/nome).
- Subpastas, etiquetas múltiplas.
- Progresso por capítulo/obra separado do site (o site *é* a obra).
- Mudanças no Studio.
- Chave de API ou URL do servidor Custom AI por site (continuam globais).

## Anti-objetivos (falharia mesmo funcionando)

- Abrir uma obra e cair na página inicial do site, ou numa posição errada sem aviso, depois de fechar o
  app.
- Perder sites, idiomas ou favoritos dos usuários na atualização do banco (migração 5→6 destrutiva).
  O `fallbackToDestructiveMigration(true)` do `DataModule` apaga tudo se a migração faltar ou falhar no
  schema check: a migração tem de existir e ter teste.
- O arrastar disparar por engano ao rolar a lista.
- Um site com modelo próprio traduzir com o modelo global (ou vice-versa) sem o usuário saber.

## Restrições

- Kotlin, Compose, Room (DB versão 5 hoje), Hilt, DataStore. Seguir os padrões existentes do módulo.
- Room sem schema exportado: o SQL da migração tem de bater com o gerado pelo Room
  (`PanelglassDb.kt:43-47`), igual ao `MIGRATION_4_5`.
- Strings novas em `core/ui/src/main/res/values/strings.xml` e nas 16 traduções (`values-*`); pt-BR com
  texto real, as outras podem ficar com o texto em inglês se for o padrão do projeto para strings
  novas (verificar como os PRs anteriores fizeram).
- Backup (`AppBackup`, versão 1, `ignoreUnknownKeys`) tem de carregar os campos novos e continuar lendo
  arquivos antigos.
- CHANGELOG: linha em `## [Unreleased]` por mudança visível (regra do `CONTRIBUTING.md`).
- Testes: `./gradlew testDebugUnitTest :core:model:test` passando; atualizar `LibraryScreenTest`,
  `LibraryViewModelTest`, `AppBackupTest`, testes de migração.

## Abordagens consideradas

**Progresso de leitura**
- A) **Guardar no próprio `Site`** (`lastUrl`, `lastTitle`, posição, `lastReadAt`). Escolhida: o site é
  a obra, 1:1, sem tabela nova, entra no backup junto.
- B) Tabela `reading_progress` por URL. Permite progresso por capítulo, mas o dono quer um "continuar"
  por obra; complexidade sem uso.

**Posição de rolagem**
- A) **Âncora por imagem + fração da página, com espera de carregamento.** Guarda a chave da imagem
  visível no topo (mesma `keyOf` do `mt.js`, `currentSrc`) e o deslocamento dentro dela, mais
  `scrollY/scrollHeight` como reserva. Ao voltar: espera a imagem existir no DOM e rola até ela; se não
  achar, usa a fração. Escolhida: webtoons carregam imagens aos poucos, então um `scrollY` cru cai no
  lugar errado.
- B) Só `scrollY` em px. Simples, mas erra quando o lazy-load ainda não montou a página.

**Pastas**: 1 pasta por site, 1 nível (escolha do dono). Tabela `folders` + `Site.folderId`.

**Favoritos**: a seção "Fixados" sai da lista de Sites; favoritos só na aba nova (escolha do dono).

**Engrenagem**: no card do site (escolha do dono).

**Modelo por site**
- A) **`Site.model` + `TranslateConfig.model`, e os motores leem o modelo do config.** Escolhida: o
  ponto de decisão já é o `TranslateConfig` (o `engineId` por site já funciona assim).
- B) Trocar o modelo global ao entrar no site. Rejeitada: efeito colateral global, corre risco de
  vazar entre sites.

## Desenho

### Dados (migração 5 → 6)

`Site` ganha:
- `model: String?`: modelo do motor deste site; `null` = segue as preferências.
  (`engineId: EngineId?` já existe; passa a ser editável.)
- `folderId: Long?`: pasta; `null` = sem pasta (raiz).
- `lastUrl: String?`, `lastTitle: String?`, `lastReadAt: Long?` (epoch ms).
- `lastAnchorKey: String?`, `lastAnchorOffset: Float?` (px CSS dentro da imagem), `lastScrollFraction: Float?`.
- O favorito reaproveita a coluna `pinned`. No Kotlin a propriedade passa a se chamar `favorite`
  com `@ColumnInfo(name = "pinned")`, para não precisar renomear a coluna. `bestMatch` continua usando
  como critério de desempate.

Nova tabela `folders`: `id` (PK autoinc), `name`, `sortOrder`, `createdAt`.
Apagar uma pasta move os sites dela para a raiz (`folderId = null`), sem apagar sites.

Migração `MIGRATION_5_6` (ALTER TABLE ADD COLUMN para cada campo + CREATE TABLE folders), com teste no
padrão de `Migration4To5Test`; atualizar `UnmigratedVersionsTest`.

Backup: `BackupSite` ganha `model`, `folder` (nome da pasta, não id), `lastUrl`, `lastTitle`,
`lastReadAt`, âncora/fração; `BackupFile` ganha `folders: List<String>` (nomes, em ordem). Restaurar
cria as pastas por nome. O campo JSON `pinned` continua com esse nome (compatível com backups antigos).

### Modelo por site

- `TranslateConfig` ganha `model: String?`. `Settings.resolve(site)` preenche: se o site tem `engineId`,
  usa `site.model ?: settings.modelFor(engineId do site)`; senão `settings.modelFor(engine global)`.
  O site só guarda `model` quando difere do padrão daquele motor (mesma regra dos idiomas: igual ao
  padrão vira `null`).
- Gemini, OpenRouter e Custom (e a validação em `EngineRegistry.resolve`, e o `knownModel`/`reloadConfig` do leitor) passam a usar `cfg.model` quando presente, em vez de ler
  `settings.current().modelFor(id)`. `EngineRegistry.resolve` valida o modelo do config.
- Chave do `PatchCache` inclui o modelo (hoje só o motor), para não reaproveitar tradução de outro modelo.
- Rótulo do motor no leitor (`engineLabel`) mostra o modelo efetivo do site.
- Escolher motor/modelo dentro do leitor, quando o leitor está num site salvo, grava no **site**, e não
  no global. Fora de site salvo, continua global como hoje.
- UI (diálogo de adicionar e folha da engrenagem): card "Tradução" com De / Para / **Motor** / **Modelo**.
  Motor mostra "Padrão (Gemini)" enquanto segue as preferências; Modelo aparece só para motores com
  modelo (`EngineId.hasModel`), com as mesmas escolhas da tela de preferências (lista do Gemini,
  sugestões do Custom, campo livre), e "Padrão (x)". Motor sem chave configurada mostra aviso
  "Configure a chave em Ajustes", sem bloquear.

### Abrir direto + engrenagem

- `SiteCard`: tocar → abre o leitor no ponto salvo (ver Progresso). O `OpenSiteDialog` e o
  `openWith` saem.
- Canto direito do card: ⭐ (favoritar) e ⚙ (configurar).
- ⚙ abre a folha de configuração (o `SiteConfigSheet` de hoje, ampliado): nome, URL inicial,
  De/Para/Motor/Modelo, **Pasta** (escolher / nenhuma / nova pasta), Favorito, Bloquear anúncios,
  **"Recomeçar do início"** (apaga o progresso; aparece só se houver progresso), Apagar.
- O card mostra, embaixo do host, o título da última página lida (`lastTitle`) e "há X"; sem progresso
  mostra só o host.

### Progresso de leitura

- **De qual site é o progresso:** do site aberto pelo card (`siteId` da rota, já existe como
  `pinnedSiteId`), enquanto o host da página bater com o do site (mesma regra do `siteFor`). Navegar
  para outro host não grava. Abrir pelo Histórico ou pela barra de busca grava no site que o
  `bestMatch` achar, se houver.
- **Quando grava:** a URL e o título em `onPageFinished`; a posição a cada rolagem assentada (o
  `SETTLE_MS` de 450 ms que já existe), no máximo uma escrita no banco a cada ~2 s, e sempre ao sair do
  leitor / app ir para segundo plano.
- **Como lê a posição:** função nova no `mt.js` (somente leitura, mesma ponte congelada) que devolve a
  chave da primeira imagem que cruza o topo da viewport, o deslocamento dentro dela, e
  `scrollY/scrollHeight`.
- **Ao abrir:** carrega `lastUrl ?: url`. Após `onPageFinished`, tenta por até ~10 s (a cada ~300 ms):
  achar a imagem da âncora → `scrollTo` nela + deslocamento; senão, se a página já tem altura suficiente,
  rola para a fração. Enquanto restaura, a tradução automática espera (para não traduzir a tela do topo
  à toa); um toque do usuário cancela a restauração. Se não conseguir, fica onde estiver, sem erro.
- Restaurar escreve no DOM só pelo `window.scrollTo` (já usado pelo scan de página inteira).

### Pastas e arrastar

- Aba Sites: busca no topo; depois as **pastas** (cards com ícone de pasta, nome e contagem); depois
  "+ Nova pasta" e "+ Adicionar site"; depois os sites sem pasta. Tocar numa pasta abre a lista dela
  (mesma tela, com cabeçalho "‹ Nome da pasta" e voltar pelo botão/gesto de voltar).
- Segurar um site (long-press) o "levanta": o card segue o dedo e as pastas visíveis viram alvos
  (destacam quando o card está por cima). Soltar sobre uma pasta move o site; soltar fora cancela.
  Dentro de uma pasta, aparece no topo um alvo "Tirar da pasta" durante o arraste. Vibração curta ao
  levantar.
- Alternativa acessível: "Pasta" na folha da engrenagem.
- Segurar uma pasta abre renomear / apagar.
- A busca filtra sites de todas as pastas (resultado plano).

### Aba Favoritos

- Barra: Sites · **Favoritos** (ícone ⭐) · Histórico · Studio · Ajustes. Nova rota `favorites`.
- Lista plana dos sites favoritos, mesmo card (toque abre no ponto salvo, ⭐ e ⚙), ordenada por
  `lastReadAt` desc (os lidos por último primeiro), depois nome. Vazio: texto explicando que a ⭐ no
  card adiciona.

## Decisões de detalhe (tomadas por quem escreveu, após a revisão)

1. **Precedência de motor/modelo:** motor passado na abertura da sessão (rota `engine`) > `Site.engineId`
   > motor global. Modelo: `Site.model` > `settings.modelFor(motor efetivo)` (inclui o mapeamento de
   `RETIRED_MODELS` para o padrão). Site com `engineId` e `model = null` usa o modelo global *daquele
   motor*. `SessionLanguages` continua mexendo só nos idiomas.
2. **"Tentar outro modelo" / sugestão de modelo do Gemini no leitor** (`alternativeModel`/`useModel`):
   dentro de site salvo gravam em `Site.model` (e `Site.engineId` se for o caso); `knownModel` e
   `reloadConfig` passam a comparar o modelo *efetivo* (`cfg.model`). Fora de site salvo, global.
   Isso também vale para `EngineRegistry.resolve` (valida `cfg.model`).
3. **Só grava progresso quando o leitor foi aberto por um card** (Sites ou Favoritos, ou seja, com `siteId`
   na rota), e enquanto o host bater com o do site. Abrir pelo Histórico ou pela busca não grava. Motivo:
   duas obras no mesmo host seriam confundidas pelo `bestMatch`. Sem restrição de caminho: capítulos
   costumam ficar fora do caminho da página da obra (ex.: `/title/x` → `/chapter/y`).
4. **`lastUrl` velho** (link expirado, redirecionou para login): abre mesmo assim; páginas de outro host
   não gravam; a engrenagem tem "Recomeçar do início".
5. **Âncora instável:** chaves `canvas#…`, `blob:` e `data:` não são guardadas como âncora; nesses sites
   só a fração é usada. Ao restaurar com sucesso (âncora ou fração), mostra um aviso curto "Continuando
   de onde você parou". Se não conseguir, nada é mostrado e a página fica no topo.
6. **Motor sem chave no site:** permitido; ao traduzir, aparece o erro de chave ausente que já existe hoje.
7. **Cache:** o modelo entra na chave do `PatchCache`; perder o cache antigo uma vez é aceitável (ele quase
   não acerta hoje, ver Fase 2).
8. **Backup:** sites casam por `addressKey(url)` (como hoje). Para um site existente, o progresso do backup
   só substitui o local se o `lastReadAt` dele for mais novo. Nomes de pasta são únicos (sem diferenciar
   maiúsculas): criar/renomear com nome repetido é recusado na UI; na restauração, pasta com o mesmo nome
   é reaproveitada, e pasta citada por um site mas ausente da lista é criada.
9. **Lista de Sites:** todos os sites continuam aparecendo (favoritos inclusive, com ⭐ acesa), só some a
   seção "Fixados". A query do `SiteDao` deixa de ordenar por `pinned DESC`. Sites que eram fixados viram
   favoritos na migração (mesma coluna).
10. **Favoritos:** ordem `lastReadAt` desc; nunca lidos no fim, por nome.
11. **Arrastar:** durante o arraste, a lista rola sozinha quando o dedo chega perto da borda; "Tirar da
    pasta" só existe dentro de uma pasta.

## Fase 2 (depois, desenho próprio)

Trocar a chave do cache de traduções de "hash dos pixels da tela" (que quase nunca acerta depois de
rolar) para uma chave por imagem (URL da imagem + config), para que o capítulo retomado abra já
traduzido. Os patches hoje são relativos à viewport, então isso exige guardar patches relativos à
imagem: vai ter seu próprio desenho e plano.

## Deixado para quem implementa

- Nome exato das strings e ícones; animação do arraste; tamanho dos alvos.
- Como expor o seletor de modelo reaproveitando os componentes de `feature/settings`
  (mover para `core/ui` se precisar).
- Detalhes do throttle de escrita do progresso.
