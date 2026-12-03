# Biblioteca de sites: Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Transformar a aba Sites numa biblioteca de obras: abrir direto no ponto onde parou, pastas com arrastar, favoritos numa aba própria, engrenagem no card e motor/modelo de tradução por site.

**Architecture:** Tudo novo mora no `Site` (Room, migração 5→6) mais uma tabela `folders`. O modelo por site entra no `TranslateConfig` e desce até os motores via `TranslateRequest.model`. O progresso é lido da página por uma função nova, somente leitura, no `mt.js`, gravado pelo `ReaderViewModel` com updates parciais (sem sobrescrever a linha inteira) e restaurado na abertura.

**Tech Stack:** Kotlin 2.2, Jetpack Compose (BOM 2025.08), Room 2.7 (sem schema exportado), Hilt, DataStore, WebView + JS injetado, JUnit4/Robolectric 4.14 (core/data, feature/*), JUnit5 (core/model, core/engine).

**Spec:** `docs/superpowers/specs/2026-12-03-biblioteca-de-sites-design.md`. Leia-a inteira antes da primeira task; a seção "Decisões de detalhe" vale como requisito.

Pacote raiz: `com.smnexstudio.panelglass`. Abreviações de caminho usadas abaixo:
- `MODEL` = `core/model/src/main/kotlin/com/smnexstudio/panelglass/core/model`
- `DATA` = `core/data/src/main/kotlin/com/smnexstudio/panelglass/core/data`
- `ENGINE` = `core/engine/src/main/kotlin/com/smnexstudio/panelglass/core/engine`
- `BROWSER` = `feature/browser/src/main/kotlin/com/smnexstudio/panelglass/feature/browser`
- `LIBRARY` = `feature/library/src/main/kotlin/com/smnexstudio/panelglass/feature/library`
- Testes ficam no espelho `src/test/kotlin/...` de cada módulo.

## Global Constraints

- Build e testes: `./gradlew assembleDebug` e `./gradlew testDebugUnitTest :core:model:test` passando ao fim de cada task.
- Room sem schema exportado: o SQL de migração tem de ser **idêntico** ao gerado pelo Room (conferir no `PanelglassDb_Impl` gerado em `core/data/build/generated/ksp/.../PanelglassDb_Impl.java` depois de compilar). Diferença = schema check falha = `fallbackToDestructiveMigration(true)` **apaga o banco do usuário**.
- Escritas de progresso/favorito/pasta usam `@Query UPDATE` parciais. Nunca `sites.update(site)` com uma cópia possivelmente velha a partir do leitor.
- Strings novas: `core/ui/src/main/res/values/strings.xml` (inglês) **e** as 15 pastas `values-*` (ar, b+zh+Hans, b+zh+Hant, de, es, fr, hi, in, it, ja, ko, pt, ru, th, vi), traduzidas. pt-BR com cuidado (é a língua do dono).
- Nada de `addJavascriptInterface`; funções novas do `mt.js` são somente leitura e devolvem JSON pequeno (bem abaixo de `MAX_BRIDGE_REPLY`).
- CHANGELOG: uma linha por mudança visível em `## [Unreleased]`, cada entrada numa linha só.
- Commits no imperativo, em inglês, terminando com `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Ignore `core/model/bin/` (cópias velhas compiladas); edite só `src/main`.

## Review Focus

1. **Usuário atualizando o app com sites, favoritos e idiomas salvos** → tudo continua lá depois da migração 5→6 (Task 1, `Migration5To6Test.sitesSurviveWithFavoritesAndLanguages`).
2. **Usuário mexe na engrenagem (muda idioma) enquanto o leitor grava progresso** → nenhuma das duas escritas apaga a outra (Task 1, `SiteDaoProgressTest.progressUpdateKeepsOtherColumns`; Task 6 usa só `saveProgress`).
3. **Site com canvas/blob (âncora instável) ou página que nunca chega na altura salva** → restauração cai na fração ou desiste em ~10 s sem travar a tradução (Task 6, `ReadingRestoreTest.unstableKeysAreNotAnchors`, `.givesUpAfterDeadline`).
4. **Dois sites (duas obras) no mesmo domínio** → progresso só vai para o site aberto pelo card (Task 6, `ProgressTargetTest.historyOpenDoesNotSave`).
5. **Arrastar começando por engano ao rolar a lista** → só começa depois de segurar; rolar normal não move site (Task 7, `LibraryScreenTest.scrollDoesNotStartDrag`).

---

### Task 1: Dados: colunas novas no `Site`, tabela `folders`, migração 5→6, DAOs e repositórios

**Files:**
- Modify: `MODEL/Site.kt` (entidade `Site`; criar `Folder` no mesmo arquivo, depois de `Site`)
- Modify: `DATA/db/PanelglassDb.kt` (versão 6, `Folder::class` nas entidades, `MIGRATION_5_6`, `folders()` DAO)
- Modify: `DATA/db/Daos.kt` (`SiteDao`, novo `FolderDao`)
- Modify: `DATA/repo/Repositories.kt` (`SiteRepository`, novo `FolderRepository`)
- Modify: todo uso de `Site.pinned`/`setPinned` (`grep -rn "pinned\|setPinned" --include=*.kt core feature app`), incluindo `Site.bestMatch`, `AppBackup` (só o renome por enquanto), `LibraryScreen`/`LibraryViewModel` (compila; a UI muda na Task 5)
- Test: `core/data/src/test/.../db/Migration5To6Test.kt` (novo), `.../db/SiteDaoProgressTest.kt` (novo), `.../db/UnmigratedVersionsTest.kt` (CURRENT = 6, KDoc cita 3, 4 e 5), `core/model/src/test/.../SiteMatchTest.kt`

**Interfaces:**
- Produces:
  - `Site` com: `@ColumnInfo(name = "pinned") val favorite: Boolean = false`, `val model: String? = null`, `val folderId: Long? = null`, `val lastUrl: String? = null`, `val lastTitle: String? = null`, `val lastReadAt: Long? = null`, `val lastAnchorKey: String? = null`, `val lastAnchorOffset: Float? = null`, `val lastScrollFraction: Float? = null`. Mantém todos os campos atuais. `val hasProgress: Boolean get() = lastUrl != null`.
  - `@Entity(tableName = "folders") data class Folder(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val sortOrder: Int = 0, val createdAt: Long = 0)`
  - `data class ReadingSpot(val url: String, val title: String, val readAt: Long, val anchorKey: String?, val anchorOffset: Float?, val scrollFraction: Float?)` em `MODEL/Site.kt`
  - `SiteDao`: `observeAll()` ordena `sortOrder ASC, name COLLATE NOCASE ASC` (sem `pinned DESC`); `observeFavorites(): Flow<List<Site>>` = favoritos ordenados por `lastReadAt IS NULL, lastReadAt DESC, name COLLATE NOCASE`; `setFavorite(id: Long, favorite: Boolean)`; `setFolder(id: Long, folderId: Long?)`; `saveProgress(id, url, title, readAt, anchorKey, anchorOffset, scrollFraction)`; `clearProgress(id: Long)`; `clearFolder(folderId: Long)` (põe `folderId = NULL` nos sites da pasta); `setEngine(id: Long, engineId: EngineId?, model: String?)`.
  - `FolderDao`: `observeAll(): Flow<List<Folder>>` (por `sortOrder`, depois nome), `all()`, `insert(folder): Long`, `rename(id, name)`, `delete(id)`, `byName(name): Folder?` (comparação `COLLATE NOCASE`), `nextSortOrder()`.
  - `SiteRepository`: `favorites: Flow<List<Site>>`, `setFavorite(site: Site, favorite: Boolean)`, `moveToFolder(siteId: Long, folderId: Long?)`, `saveProgress(siteId: Long, spot: ReadingSpot)`, `clearProgress(siteId: Long)`, `setEngine(siteId: Long, engineId: EngineId?, model: String?)`. Remove `setPinned`.
  - `FolderRepository @Inject constructor(db: PanelglassDb)`: `folders: Flow<List<Folder>>`, `create(name: String): Result<Long>`, `rename(id: Long, name: String): Result<Unit>`, `delete(id: Long)` (numa transação: `sites.clearFolder(id)` depois `folders.delete(id)`). Nome vazio (depois de `trim`) ou repetido (`byName`, ignorando maiúsculas) → `Result.failure(FolderNameException(reason))` com `enum class FolderNameProblem { BLANK, TAKEN }`.
  - `PanelglassDb.MIGRATIONS = arrayOf(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)`.

- [ ] **Step 1: Escrever `Migration5To6Test`** no padrão de `Migration4To5Test` (Robolectric, sdk 34). `V5_SCHEMA` = `V4_SCHEMA` daquele teste + `ALTER TABLE glossary ADD COLUMN pronoun TEXT` + a tabela `series_notes` do `MIGRATION_4_5`. Testes:
  - `sitesSurviveWithFavoritesAndLanguages`: insere `sites` v5 com `pinned=1, sourceLang='KO', targetLang='PT', engineId='GEMINI'`; abre com migrações; `db.sites().all().single()` tem `favorite == true`, `sourceLang == Lang.KO`, `targetLang == Lang.PT`, `engineId == EngineId.GEMINI`, `model == null`, `folderId == null`, `lastUrl == null`.
  - `foldersTableWorks`: `db.folders().insert(Folder(name = "Ação"))` e depois `observeAll().first().single().name == "Ação"`.
- [ ] **Step 2: Escrever `SiteDaoProgressTest`** (Room in-memory, Robolectric):
  - `progressUpdateKeepsOtherColumns`: site com `sourceLang = Lang.KO`, `favorite = true`; `saveProgress(...)` com url `https://x.com/c/2`, `readAt = 1000`, `anchorKey = "https://x.com/i/5.jpg"`, `anchorOffset = 120f`, `scrollFraction = 0.4f`; depois `byId` tem os 6 campos de progresso iguais **e** `sourceLang == Lang.KO`, `favorite == true`.
  - `clearProgressNullsOnlyProgress`: depois de `clearProgress`, os 6 campos `last*` são null, e o resto fica igual.
  - `deletingFolderMovesSitesToRoot`: `FolderRepository.delete` deixa `folderId == null` e o site continua existindo.
  - `folderNamesAreUniqueIgnoringCase`: `create("Ação")` ok; `create("ação")` é `Result.failure` com `TAKEN`; `create("  ")` é failure `BLANK`.
  - `favoritesOrderByLastReadThenName`: B (`readAt` 2000), A (`readAt` 1000), C (sem leitura), "a" (sem leitura) → ordem `[B, A, "a", C]`.
- [ ] **Step 3: Rodar e ver falhar.** Run: `./gradlew :core:data:testDebugUnitTest --tests "*Migration5To6Test" --tests "*SiteDaoProgressTest"`. Expected: falha de compilação (`favorite`, `folders()`, `Folder` não existem).
- [ ] **Step 4: Implementar** as entidades, DAOs, repositórios e o renome `pinned` → `favorite`, como em **Produces**. No `bestMatch`, o desempate passa a usar `it.favorite`.
- [ ] **Step 5: Gerar o SQL exato.**
  - Rode `./gradlew :core:data:kspDebugKotlin`.
  - Copie de `PanelglassDb_Impl` o `CREATE TABLE IF NOT EXISTS \`folders\` ...` para dentro de `MIGRATION_5_6`.
  - Para cada coluna nova de `sites`, use `ALTER TABLE \`sites\` ADD COLUMN \`<nome>\` <TIPO>`, com o mesmo tipo que o Room gera: TEXT, INTEGER ou REAL, todas anuláveis, sem default.
- [ ] **Step 6: Atualizar `UnmigratedVersionsTest`** (`CURRENT = 6`, `assertTrue(... "folders" ...)`) e `SiteMatchTest` (troca `pinned` por `favorite`).
- [ ] **Step 7: Rodar.** Run: `./gradlew :core:data:testDebugUnitTest :core:model:test`. Expected: tudo PASS.
- [ ] **Step 8: Commit.** Mensagem: `Add folders, favorites and reading progress to sites (DB v6)`

---

### Task 2: Backup com modelo, pasta e progresso

**Files:**
- Modify: `DATA/backup/AppBackup.kt`
- Test: `core/data/src/test/.../backup/AppBackupTest.kt`

**Interfaces:**
- Consumes: Task 1 (`Site` novo, `FolderDao`, `Folder`).
- Produces:
  - `BackupFile.folders: List<String> = emptyList()`, com os nomes em `sortOrder`.
  - `BackupSite` ganha, todos com default para ler arquivos velhos: `model: String? = null`, `folder: String? = null`, `lastUrl`, `lastTitle`, `lastReadAt: Long?`, `lastAnchorKey`, `lastAnchorOffset: Float?` e `lastScrollFraction: Float?`.
  - O campo JSON `pinned` **continua com esse nome**, com o valor de `site.favorite`.
  - `BackupFile.VERSION` continua 1: só há campos novos opcionais.

- [ ] **Step 1: Escrever os testes** em `AppBackupTest`:
  - `roundTripKeepsModelFolderAndProgress`
    - Montagem: site com `model = "gemini-2.5-pro"`, pasta "Isekai", `lastUrl = "https://x.com/c/9"`, `lastReadAt = 5000`, `lastScrollFraction = 0.5f`.
    - Ação: `create` e depois `restore` num banco vazio.
    - Esperado: tudo igual, e existe a pasta "Isekai" com o site dentro.
  - `restoreReusesFolderByNameIgnoringCase`: já existe a pasta "isekai". Restaurar a pasta "Isekai" não cria uma segunda, e o site vai para a pasta existente.
  - `restoreCreatesFolderMissingFromList`: um `BackupSite.folder = "Romance"` sem "Romance" em `folders` cria a pasta.
  - `newerLocalProgressWins`
    - Montagem: o site local tem `lastReadAt = 9000` e `lastUrl = A`; o backup tem `lastReadAt = 5000` e `lastUrl = B`.
    - Esperado: depois do restore fica `A`.
    - Inverso: backup `9000`, local `5000` → fica o do backup.
  - `oldFileWithoutNewFieldsStillLoads`: JSON literal sem nenhum campo novo e com `"pinned": true` → `favorite == true` e nada quebra.
- [ ] **Step 2: Rodar e ver falhar.** Run: `./gradlew :core:data:testDebugUnitTest --tests "*AppBackupTest"`. Expected: FAIL (os campos não existem).
- [ ] **Step 3: Implementar.**
  - `create()` preenche os campos novos e `folders`.
  - `restore()` resolve as pastas por nome antes dos sites, dentro da mesma transação: `byName`, senão `insert` com `nextSortOrder`.
  - Na atualização de um site existente: mantém `id`, `sortOrder` e `iconUrl` (como hoje). Os campos `last*` vêm do backup só se `b.lastReadAt` for maior que o `lastReadAt` local (null conta como 0).
  - `model` é cortado em `MAX_NAME_CHARS`.
  - O `lastUrl` passa por `WebUrl.https` e `MAX_URL_CHARS`; se for inválido, fica null.
- [ ] **Step 4: Rodar.** Expected: PASS.
- [ ] **Step 5: Commit.** Mensagem: `Back up site model, folder and reading progress`

---

### Task 3: Modelo por site no pipeline e nos motores

**Files:**
- Modify: `MODEL/Translate.kt` (`TranslateConfig`, `TranslateRequest` e o `subset` na linha ~105)
- Modify: `MODEL/Settings.kt` (`resolve`)
- Modify: `ENGINE/BatchingTranslator.kt` (`Pending`/`LaneKey` carregam o modelo; linha ~234 passa `model`)
- Modify: `ENGINE/llm/LlmEngine.kt` (`complete` ganha `model: String?`; `translate` passa `req.model`)
- Modify: `ENGINE/llm/LlmEngines.kt` (Gemini em ~65, `OpenAiCompatibleEngine.complete` em ~243, OpenRouter em ~283), `ENGINE/llm/CustomOpenAiEngine.kt` (~70)
- Modify: `ENGINE/EngineRegistry.kt` (`resolve`)
- Modify: `DATA/cache/PatchCache.kt` (`key`), `core/pipeline/.../TranslationPipeline.kt:172`
- Test: `core/model/src/test/.../SettingsResolveTest.kt` (novo), `core/engine/src/test/.../ModelPinningTest.kt` (ou um teste novo `SiteModelTest.kt` usando `Fakes.kt`), `BatchingTranslatorTest`, `core/data/src/test/.../cache/PatchCacheTest.kt`

**Interfaces:**
- Consumes: `Site.model` (Task 1).
- Produces:
  - `TranslateConfig.model: String? = null`: o modelo efetivo; null em motores sem modelo.
  - `Settings.resolve(site)`:
    - `engineId = site?.engineId ?: engineId`.
    - `model = if (engineId.hasModel) (site?.model?.trim()?.takeIf { it.isNotEmpty() && it !in RETIRED_MODELS } ?: modelFor(engineId)) else null`.
    - O `site.model` só vale quando o site também tem `engineId`. Sem `engineId`, o modelo do site é ignorado e vale `modelFor(engine global)`.
  - `fun TranslateConfig.withEngine(id: EngineId, settings: Settings, siteModel: String? = null): TranslateConfig`: troca motor **e** modelo juntos (para o leitor; Task 4).
  - `TranslateRequest(..., model: String? = null)`, como último parâmetro do construtor; `subset` repassa o valor.
  - `LlmEngine.complete(apiKey, system, turns, maxOutputTokens, model: String?)`: cada motor usa `model?.takeIf { it.isNotBlank() } ?: settings.current().modelFor(id)`.
  - `OpenAiCompatibleEngine.model()` vira `model(override: String?)`.
  - `EngineResolver.resolve(id: EngineId, model: String? = null)`: valida `model ?: modelFor(id)`, que não pode ser vazio.
  - `PatchCache.key(..., model: String = "")` acrescenta `"|m:$model"` só se não for vazio. O pipeline passa `cfg.model.orEmpty()`.

- [ ] **Step 1: Escrever `SettingsResolveTest`** (JUnit5):
  - `siteWithEngineAndModelUsesIt`: `Settings(engineId = GOOGLE, models = mapOf(GEMINI to "g-flash"))` + `Site(engineId = GEMINI, model = "g-pro")` → `engineId == GEMINI`, `model == "g-pro"`.
  - `siteEngineWithoutModelUsesGlobalModelOfThatEngine` → `"g-flash"`.
  - `siteModelWithoutEngineIsIgnored`: `Site(model = "x")`, global GEMINI com `"g-flash"` → `"g-flash"`.
  - `retiredSiteModelFallsBack`: `Site(engineId = GEMINI, model = "gemini-2.0-flash")` → `EngineId.GEMINI.defaultModel`.
  - `engineWithoutModelHasNullModel`: GOOGLE → `model == null`.
- [ ] **Step 2: Escrever o teste do motor.** Com os fakes de `Fakes.kt`, um `TranslateRequest(..., model = "site-model")` enviado ao Custom/Gemini usa `"site-model"` na requisição (veja como `CustomOpenAiEngineTest` inspeciona o corpo). Sem `model`, usa o do `Settings`.
- [ ] **Step 3: Escrever os testes do batching e do cache.**
  - Em `BatchingTranslatorTest`: dois itens com o mesmo motor e modelos diferentes **não** entram na mesma chamada.
  - Em `PatchCacheTest`: `key(..., model = "")` é igual à chave antiga; `model = "a"` é diferente de `model = "b"`.
- [ ] **Step 4: Rodar e ver falhar.** Run: `./gradlew :core:model:test :core:engine:testDebugUnitTest :core:data:testDebugUnitTest`. Expected: falha de compilação ou de asserção nos testes novos.
- [ ] **Step 5: Implementar** conforme **Produces**. Siga `grep -rn "modelFor(" core feature` para não deixar leitura do modelo global no caminho da tradução. O `GeminiEngine.alternativeTo` e o Studio continuam com o global.
- [ ] **Step 6: Rodar.** Run: `./gradlew testDebugUnitTest :core:model:test`. Expected: PASS.
- [ ] **Step 7: Commit.** Mensagem: `Carry a per-site model from TranslateConfig down to the engines`

---

### Task 4: Leitor respeita e grava o motor e o modelo do site

**Files:**
- Modify: `BROWSER/ReaderViewModel.kt`:
  - `knownModel` e `rememberModel` (~875-880)
  - `reloadConfig` (~886)
  - `attach` (~937)
  - `alternativeModel` e `useModel` (~715-727)
  - `switchToOnDevice` (~991)
  - `selectEngine` (~1001)
  - `engineLabel` (~1018)
  - `onPageStarted` (~1051)
- Test: `feature/browser/src/test/.../SiteEngineChoiceTest.kt` (novo), testando lógica pura extraída

**Interfaces:**
- Consumes: `TranslateConfig.model` e `withEngine` (Task 3), `SiteRepository.setEngine` (Task 1).
- Produces: `internal object SiteEngineChoice` em `BROWSER/SiteEngineChoice.kt`, com:
  - `fun target(site: Site?, openedFromCard: Boolean): Target`
  - `enum class Target { SITE, GLOBAL }`
  - Regra: `SITE` quando `site != null`. A spec diz "leitor num site salvo", e isso vale também quando o site foi achado pelo `bestMatch`.

- [ ] **Step 1: Escrever `SiteEngineChoiceTest`.**
  - `savedSiteWritesToSite`: `target(Site(id = 3, ...), true) == SITE`.
  - `noSiteWritesGlobal`: `target(null, false) == GLOBAL`.
- [ ] **Step 2: Rodar e ver falhar.** Run: `./gradlew :feature:browser:testDebugUnitTest --tests "*SiteEngineChoiceTest"`. Expected: falha de compilação.
- [ ] **Step 3: Implementar.**
  - `knownModel` passa a guardar `cfg.engineId to cfg.model.orEmpty()`. `reloadConfig` compara com `cfg.model` (o modelo efetivo do site) em vez de `s.modelFor(...)`.
  - `selectEngine(id)`:
    - Se `SITE`: `sites.setEngine(site.id, id, null)`, e o config usa `withEngine(id, settings)`.
    - Se `GLOBAL`: comportamento de hoje.
  - `useModel(model)`:
    - Se `SITE`: `sites.setEngine(site.id, GEMINI, model)`.
    - Se `GLOBAL`: `settingsRepo.setModel` (hoje).
    - Nos dois casos o config é atualizado com `model`.
  - `alternativeModel()`: usa `_ui.value.config?.model ?: modelFor(GEMINI)`.
  - `engineLabel()`: usa `cfg.model`.
  - `onPageStarted`: ao manter o motor da sessão, mantém também o modelo da sessão. Ou seja, copia `engineId` **e** `model` do config anterior.
- [ ] **Step 4: Rodar** `./gradlew :feature:browser:testDebugUnitTest assembleDebug`. Expected: PASS e build ok.
- [ ] **Step 5: Commit.** Mensagem: `Reader reads and saves the engine and model per site`

---

### Task 5: Abrir direto, card com ⭐ e ⚙, folha de configuração e diálogo de adicionar com motor/modelo

**Files:**
- Modify: `LIBRARY/LibraryScreen.kt`:
  - remove `OpenSiteDialog` (L300-334) e o estado `opening`
  - `SiteCard` (L209-254)
  - `AddSiteDialog` (L261-298)
  - `SiteConfigSheet` (L350-395)
- Modify: `LIBRARY/LibraryViewModel.kt`:
  - remove `openWith`
  - `add(...)` ganha `engineId` e `model`
  - `toggleFavorite` substitui `togglePin`
  - novo `restartReading(site)`
- Create: `LIBRARY/EngineModelRows.kt` (as linhas Motor/Modelo e o sheet de escolha de modelo)
- Modify: `feature/library/build.gradle.kts` (`implementation(project(":core:engine"))`, para a lista de modelos do Gemini)
- Modify: `app/src/main/kotlin/.../MainActivity.kt` L339-346: `onOpenSite` navega para `Routes.reader(site.lastUrl ?: site.url, siteId = site.id)`
- Modify: strings (veja Global Constraints)
- Test: `feature/library/src/test/.../LibraryScreenTest.kt`, `LibraryViewModelTest.kt`

**Interfaces:**
- Consumes: Task 1 (`favorite`, `setFavorite`, `clearProgress`, `setEngine`, `hasProgress`, `lastTitle`, `lastReadAt`), `EngineId.hasModel`/`offered`/`needsKey`, `Settings.modelFor`, `GeminiEngine.listModels(apiKey: String? = null)` (`ENGINE/llm/LlmEngines.kt:149`), `EngineRegistry.hasKey`.
- Produces:
  - `SiteCard(site: Site, onOpen: () -> Unit, onFavorite: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier)`. Não recebe `onLong`: o segurar é da Task 7.
  - `LibraryViewModel.add(name: String, url: String, sourceLang: Lang?, targetLang: Lang?, engineId: EngineId?, model: String?)`.
  - `LibraryViewModel.modelChoices(engine: EngineId): StateFlow<List<String>>` ou função suspensa equivalente:
    - Gemini: `listModels()` com a chave salva; em erro, lista vazia **com** a mensagem de erro exposta, sem engolir o erro.
    - Os outros motores: `[modelFor(engine)]`.
  - `@Composable fun EngineModelRows(engineId: EngineId?, model: String?, settings: Settings, onEngine: (EngineId?) -> Unit, onModel: (String?) -> Unit, modelChoices: (EngineId) -> ...)`. É usada no diálogo e na folha.
  - Regras das linhas:
    - `null` é mostrado como "Padrão (…)".
    - Escolher um valor igual ao padrão grava `null`.
    - Trocar o motor zera o modelo.
    - Motor sem chave mostra o aviso `site_engine_needs_key` ("Configure a chave em Ajustes"), sem bloquear.
- Strings novas (nomes; texto pt-BR entre parênteses): `site_engine` (Motor), `site_model` (Modelo), `site_default_value` (Padrão (%1$s)), `site_engine_needs_key` (Configure a chave em Ajustes), `site_settings` (Configurações do site), `site_restart` (Recomeçar do início), `site_last_read` (%1$s · %2$s, título e tempo relativo), `cd_favorite`/`cd_unfavorite` (Favoritar/Desfavoritar), `cd_site_settings` (Configurações). Remover `site_read_in`, `site_read`, `library_pinned` e `site_pin_to_top` se ficarem sem uso.

- [ ] **Step 1: Escrever/ajustar os testes de UI** em `LibraryScreenTest`:
  - `tapOpensSiteWithoutDialog`: clicar no card chama `onOpenSite(site)` e não existe nó com o texto do antigo "Ler em".
  - `gearOpensSettingsSheet`: clicar em `cd_site_settings` mostra `site_settings`.
  - `starTogglesFavorite`: clicar em `cd_favorite` → `vm` grava `favorite == true` no banco.
  - `restartOnlyWithProgress`: a folha de um site sem `lastUrl` não mostra `site_restart`; com `lastUrl` mostra. Clicar limpa o progresso.
  - `cardShowsLastTitle`: site com `lastTitle = "Capítulo 12"` mostra "Capítulo 12".
- [ ] **Step 2: Escrever os testes de VM** em `LibraryViewModelTest`:
  - `addStoresEngineAndModelOnlyWhenDifferentFromDefault`:
    - motor = global e modelo = o padrão do motor → `engineId == null`, `model == null`.
    - motor GEMINI e modelo `"g-pro"` com global GOOGLE → grava os dois.
  - `geminiModelListFailureIsReported`: o fake `listModels` lança erro → o estado expõe o erro, sem lista vazia silenciosa.
- [ ] **Step 3: Rodar e ver falhar.** Run: `./gradlew :feature:library:testDebugUnitTest`. Expected: FAIL.
- [ ] **Step 4: Implementar** conforme **Produces**.
  - Lista de Sites: sem a seção "Fixados". Os favoritos aparecem na ordem normal, com a ⭐ acesa.
  - O tema PAPER_INK continua com o pontinho, agora para `favorite`.
  - A folha de configuração ganha, nesta ordem:
    - Nome e URL inicial.
    - De/Para + `EngineModelRows`.
    - Pasta: só a linha, com o seletor ligado na Task 7. Aqui ela pode ficar oculta até a Task 7.
    - Favorito.
    - Bloquear anúncios.
    - `site_restart`, só quando `hasProgress`.
    - Apagar.
    - Salvar.
- [ ] **Step 5: Rodar** `./gradlew :feature:library:testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 6: Commit.** Mensagem: `Open sites directly; gear and star on the site card; per-site engine and model`

---

### Task 6: Progresso de leitura: gravar e restaurar

**Files:**
- Modify: `feature/browser/src/main/assets/mt.js`: adicionar `readingSpot()` e `findAnchor(key)` ao objeto `__mt`, e atualizar o comentário "Surface" do topo.
- Create: `BROWSER/ReadingProgress.kt`, com lógica pura e testável:
  - parse da resposta do JS
  - regra de qual site grava
  - plano de restauração
- Modify: `BROWSER/ReaderViewModel.kt`:
  - `onScroll` (L332): grava o progresso **antes** do `if (!_screen.value.active) return`
  - `onPageFinished` (L1058)
  - `attach` (L909)
  - `onCleared`
  - novo `onHidden()`
  - o auto-start do translate-on-open espera a restauração
- Modify: `BROWSER/ReaderScreen.kt`: chamar `vm.onHidden()` no `ON_STOP` (`LifecycleEventObserver` dentro de `DisposableEffect`), mostrar o aviso `reader_resumed` e cancelar a restauração no primeiro toque (já existe `onUserTouch`).
- Test: `feature/browser/src/test/.../ReadingRestoreTest.kt`, `ProgressTargetTest.kt`

**Interfaces:**
- Consumes: `SiteRepository.saveProgress`/`byId`, `ReadingSpot` (Task 1), `pinnedSiteId` e `siteFor` (ReaderViewModel), `evalInPage` e `MAX_BRIDGE_REPLY`.
- Produces:
  - JS `__mt.readingSpot()` → `{"k": <chave da imagem ou null>, "o": <px CSS do topo da imagem até o topo da viewport>, "f": scrollY/(scrollHeight-innerHeight) limitado a 0..1}`.
    - Usa o mesmo `keyOf` de `viewportMap`, extraído para uma função comum.
    - A imagem escolhida é a primeira `img` (>= 96×96) cujo retângulo cruza o topo da viewport; senão, a primeira visível.
    - `canvas`, `blob:` e `data:` → `k: null`.
  - JS `__mt.findAnchor(key)` → `{"y": <documentTop da imagem em px CSS>}` ou `{"y": null}` se a imagem não existe ou ainda não tem altura.
  - `internal object ProgressTarget { fun siteIdToSave(openedSiteId: Long?, site: Site?, url: String): Long? }`: devolve o id **só** se `openedSiteId != null`, `site?.id == openedSiteId` e o host de `url` bater com o do site (igual a `siteFor`).
  - `internal fun parseReadingSpot(raw: String?): ParsedSpot?`, com `data class ParsedSpot(val anchorKey: String?, val anchorOffset: Float?, val fraction: Float?)`:
    - Rejeita JSON inválido, `f` fora de 0..1 e `k` com mais de 1024 caracteres.
    - Uma chave que começa com `canvas#`, `blob:` ou `data:` vira `null`.
  - `internal class RestorePlan(spot: Site, now: () -> Long, deadlineMs: Long = 10_000, pollMs: Long = 300)`, com `fun next(anchorY: Float?, pageHeight: Float, viewportH: Float, elapsedMs: Long): RestoreStep`.
    - `sealed interface RestoreStep { data class ScrollTo(val y: Float): RestoreStep; object Wait: RestoreStep; object GiveUp: RestoreStep }`.
    - Regra:
      - âncora achada → `ScrollTo(anchorY + offset)`;
      - senão, se há fração e `pageHeight > viewportH * 2` → `ScrollTo(fração * (pageHeight - viewportH))`;
      - senão `Wait`, até o prazo; no prazo → `GiveUp`.
    - Depois de um `ScrollTo` por fração, o plano ainda tenta a âncora por mais 2 ciclos; se achar, corrige a posição.
  - Gravação: no máximo uma escrita a cada 2 s (`PROGRESS_WRITE_MS = 2_000`), sempre no `onHidden()` e no `onCleared()`. URL e título vêm de `onPageFinished`; a posição, do `readingSpot()` na rolagem assentada (`SETTLE_MS`).
  - Strings: `reader_resumed` ("Continuando de onde você parou").

- [ ] **Step 1: Escrever `ProgressTargetTest`.**
  - `cardOpenSavesOnSameHost`: `siteIdToSave(3, Site(id = 3, url = "https://x.com/t/a"), "https://x.com/chapter/9") == 3L`.
  - `historyOpenDoesNotSave`: `siteIdToSave(null, Site(id = 3, ...), "https://x.com/c") == null`.
  - `otherHostDoesNotSave`: `siteIdToSave(3, Site(id = 3, url = "https://x.com"), "https://login.y.com") == null`.
- [ ] **Step 2: Escrever `ReadingRestoreTest`.**
  - `unstableKeysAreNotAnchors`: `parseReadingSpot("\"{\\\"k\\\":\\\"blob:https://x/1\\\",\\\"o\\\":10,\\\"f\\\":0.3}\"")` → `anchorKey == null` e `fraction == 0.3f`. O formato tem a mesma dupla codificação que o `evaluateJavascript` devolve; veja `measurePage`.
  - `anchorWins`: `next(anchorY = 5000f, ...)` com offset 120 → `ScrollTo(5120f)`.
  - `fractionWhenPageTallEnough`: sem âncora, `fraction = 0.5`, `pageHeight = 10000`, `viewportH = 1000` → `ScrollTo(4500f)`.
  - `waitsWhilePageShort`: `pageHeight = 1500`, `viewportH = 1000` → `Wait`.
  - `givesUpAfterDeadline`: `elapsedMs = 10_001` → `GiveUp`.
  - `rejectsGarbage`: `parseReadingSpot("null") == null`, `parseReadingSpot("\"{\\\"f\\\":7}\"") == null`.
- [ ] **Step 3: Rodar e ver falhar.** Run: `./gradlew :feature:browser:testDebugUnitTest --tests "*ReadingRestoreTest" --tests "*ProgressTargetTest"`. Expected: falha de compilação.
- [ ] **Step 4: Implementar** `ReadingProgress.kt` e as funções do `mt.js`.
- [ ] **Step 5: Ligar no `ReaderViewModel`.**
  - Gravação: depois de assentar a rolagem, se `ProgressTarget.siteIdToSave(pinnedSiteId, _ui.value.site, url)` não for null, chama `readingSpot()` e depois `sites.saveProgress`, respeitando o throttle.
  - Restauração: no `attach`, guarda o `Site` aberto. Depois do primeiro `onPageFinished` cuja URL é a `lastUrl` do site, roda o loop do `RestorePlan`: `findAnchor` + `measurePage` a cada `pollMs`, com `scrollPageTo` para rolar.
  - Durante a restauração: `_autoStart` fica represado e é liberado ao terminar (`ScrollTo` final ou `GiveUp`).
  - `onUserTouch` cancela a restauração.
  - Mostra `reader_resumed` uma vez, quando houve `ScrollTo`.
  - Sites que rolam dentro de um elemento (não na janela) ficam fora de escopo: neles a fração e a âncora apontam para a janela e a restauração termina em `GiveUp` sem efeito.
- [ ] **Step 6: Rodar** `./gradlew :feature:browser:testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 7: Verificação manual** (anote o resultado no relatório da task; precisa de aparelho ou emulador):
  - Abra um site pelo card e role até o meio de um capítulo.
  - Feche o app pela lista de recentes e abra de novo.
  - O site deve abrir no mesmo capítulo, perto da mesma imagem, com o aviso.
- [ ] **Step 8: Commit.** Mensagem: `Remember and restore where each site was being read`

---

### Task 7: Pastas e arrastar

**Files:**
- Create: `LIBRARY/FolderUi.kt`, com:
  - `FolderCard`
  - `FolderSheet` (renomear/apagar)
  - `NewFolderDialog`
  - `FolderPicker`, para a folha da engrenagem
- Create: `LIBRARY/DragToFolder.kt`, com:
  - o estado do arraste
  - a função pura de alvo
  - a auto-rolagem
- Modify: `LIBRARY/LibraryScreen.kt`:
  - layout: pastas + sites da raiz, ou o conteúdo da pasta aberta
  - `BackHandler` para sair da pasta
- Modify: `LIBRARY/LibraryViewModel.kt`:
  - `folders`
  - `openFolder`
  - `createFolder`
  - `renameFolder`
  - `deleteFolder`
  - `moveToFolder`
- Modify: strings
- Test: `LibraryScreenTest.kt`, `LibraryViewModelTest.kt`, `DragToFolderTest.kt` (novo, lógica pura)

**Interfaces:**
- Consumes: `FolderRepository` e `SiteRepository.moveToFolder` (Task 1), `SiteCard` (Task 5).
- Produces:
  - `LibraryViewModel.openFolderId: StateFlow<Long?>` (null = raiz).
  - `fun openFolder(id: Long?)`
  - `fun createFolder(name: String): FolderNameProblem?`
  - `fun renameFolder(id: Long, name: String): FolderNameProblem?`
  - `fun deleteFolder(id: Long)`
  - `fun moveToFolder(siteId: Long, folderId: Long?)`
  - `internal fun dropTarget(point: Offset, targets: Map<DropTarget, Rect>): DropTarget?`, com `sealed interface DropTarget { data class Folder(val id: Long): DropTarget; object Root: DropTarget }`. O alvo é o retângulo que contém o ponto; em caso de sobreposição, o de menor área.
  - O arraste usa `Modifier.pointerInput { detectDragGesturesAfterLongPress(...) }` no card.
  - Haptic `LongPress` ao levantar.
  - O card arrastado é desenhado numa camada por cima (`graphicsLayer`/overlay), seguindo o dedo.
  - Auto-rolagem do `LazyListState` quando o dedo está a menos de 64.dp da borda.
  - Os alvos registram seus `Rect` via `onGloballyPositioned`.
  - `Root` ("Tirar da pasta") só aparece dentro de uma pasta durante o arraste.
  - A busca com texto mostra resultado plano de todas as pastas.
- Strings: `folder_new` (Nova pasta), `folder_name` (Nome da pasta), `folder_rename` (Renomear), `folder_delete` (Apagar pasta), `folder_delete_body` (Os sites voltam para a lista principal.), `folder_count` (plural: %d site / %d sites), `folder_none` (Nenhuma), `folder_remove_drop` (Tirar da pasta), `folder_name_taken` (Já existe uma pasta com esse nome), `site_folder` (Pasta).

- [ ] **Step 1: Escrever `DragToFolderTest`.**
  - `pointInsideFolderHitsIt`.
  - `pointOutsideHitsNothing`.
  - `overlappingPicksSmallest`.
- [ ] **Step 2: Escrever os testes de VM.**
  - `deleteFolderKeepsSites`.
  - `createDuplicateReturnsTaken`.
  - `moveToFolderAndBack`.
- [ ] **Step 3: Escrever os testes de UI em `LibraryScreenTest`.**
  - `foldersListedAboveRootSites`.
  - `tapFolderShowsOnlyItsSites`.
  - `backLeavesFolder`.
  - `scrollDoesNotStartDrag`: `performTouchInput { swipeUp() }` sobre um card não muda o `folderId` de ninguém.
  - `longPressDragOntoFolderMovesSite`: `performTouchInput { longClick(); moveTo(centro da pasta); up() }` (ou `down`, `advanceEventTime(600)`, `moveTo`, `up`) → o site passa a ter `folderId` da pasta.
  - `gearFolderPickerMovesSite`.
- [ ] **Step 4: Rodar e ver falhar.** Run: `./gradlew :feature:library:testDebugUnitTest`. Expected: FAIL.
- [ ] **Step 5: Implementar.**
  - Layout da raiz: busca, pastas, "+ Nova pasta", "+ Adicionar site", sites sem pasta.
  - Layout dentro de uma pasta: cabeçalho "‹ Nome", sites da pasta, e o "+ Adicionar site" já põe o site nesta pasta.
  - Segurar uma pasta abre `FolderSheet`.
- [ ] **Step 6: Rodar** `./gradlew :feature:library:testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 7: Commit.** Mensagem: `Add site folders with drag-and-drop`

---

### Task 8: Aba Favoritos

**Files:**
- Create: `LIBRARY/FavoritesScreen.kt`
- Modify: `app/src/main/kotlin/.../MainActivity.kt`:
  - `Routes.FAVORITES = "favorites"`
  - `NavTab` no índice 1 da lista (L292-297), com `Icons.Filled.Star`
  - `composable(Routes.FAVORITES)` igual ao de Sites, abrindo `Routes.reader(site.lastUrl ?: site.url, siteId = site.id)`
- Modify: strings (`nav_favorites` = Favoritos, `favorites_empty` = "Toque na ⭐ de um site para ele aparecer aqui.")
- Test: `feature/library/src/test/.../FavoritesScreenTest.kt`

**Interfaces:**
- Consumes: `SiteRepository.favorites` (Task 1), `SiteCard` e a folha de configuração (Task 5; exponha `SiteConfigSheet` se for preciso reaproveitar), `LibraryViewModel.toggleFavorite`.
- Produces: `@Composable fun FavoritesScreen(onOpenSite: (Site) -> Unit, vm: LibraryViewModel = hiltViewModel())`.

- [ ] **Step 1: Escrever os testes.**
  - `showsOnlyFavoritesInLastReadOrder`.
  - `emptyStateText`.
  - `unstarRemovesFromList`.
  - `tapOpensSite`.
- [ ] **Step 2: Rodar e ver falhar.** Run: `./gradlew :feature:library:testDebugUnitTest --tests "*FavoritesScreenTest"`.
- [ ] **Step 3: Implementar.** Coloque a aba entre Sites e Histórico; vale tanto para o `PillNavBar` quanto para o `NavRail`, que já iteram a mesma lista.
- [ ] **Step 4: Rodar** `./gradlew testDebugUnitTest :core:model:test assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit.** Mensagem: `Add a Favorites tab`

---

### Task 9: Fechamento: CHANGELOG, docs e verificação completa

**Files:**
- Modify: `CHANGELOG.md` (`## [Unreleased]`: Added folders/drag, Added Favorites tab, Added reading progress, Added per-site engine/model, Changed "site opens directly; gear on the card", Changed "pin becomes favorite")
- Modify: `docs/ARCHITECTURE.md` (tabela `sites`/`folders`, DB v6, `readingSpot`/`findAnchor` na superfície do bridge), `docs/FLOW.md` (restauração de posição antes do auto-start)

- [ ] **Step 1:** Escrever as entradas e as seções acima.
- [ ] **Step 2: Rodar tudo.** Run: `./gradlew assembleDebug testDebugUnitTest :core:model:test`. Expected: `BUILD SUCCESSFUL`, 0 falhas.
- [ ] **Step 3: Commit.** Mensagem: `Document the sites library changes`
