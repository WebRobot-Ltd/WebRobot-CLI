package org.webrobot.cli.commands

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.webrobot.cli.openapi.{JsonCliUtil, OpenApiHttp}
import picocli.CommandLine.{Command, Option, Parameters}

/** Un comando che fa una richiesta e ne stampa la risposta: griglia se `columns` non è vuoto e la risposta è un elenco. */
abstract class ApiCallCommand extends BaseSubCommand {

  protected val base = "/webrobot/api"
  protected def columns: Seq[String] = Nil
  protected def call(): JsonNode

  override def startRun(): Unit = {
    this.init()
    val node = call()
    val rows = if (node != null && node.isObject) Seq("profiles", "schedules", "executions", "deployments", "apps", "items", "data")
      .map(node.get).find(n => n != null && n.isArray).getOrElse(node) else node
    if (columns.nonEmpty && rows != null && rows.isArray) JsonCliUtil.renderArrayGrid(rows, columns: _*)
    else JsonCliUtil.printJson(node)
  }

  protected def enc(segment: String): String = apiClient().escapeString(segment)

  protected def request(method: String, path: String, query: Seq[(String, Any)] = Nil, body: AnyRef = null): JsonNode = {
    val present = query.collect { case (k, v) if v != null && v.toString.nonEmpty => k -> v.toString.asInstanceOf[AnyRef] }
    OpenApiHttp.request(apiClient(), method, base + path, OpenApiHttp.pairs(apiClient(), present: _*), body)
  }

  protected def emptyBody(): ObjectNode = apiClient().getObjectMapper.createObjectNode()

  /** JSON scritto sulla riga di comando, oppure letto da `@file`. */
  protected def json(text: String): JsonNode = {
    val t = text.trim
    val source = if (t.startsWith("@")) new String(Files.readAllBytes(Paths.get(t.substring(1))), StandardCharsets.UTF_8) else t
    apiClient().getObjectMapper.readTree(source)
  }

  /** Le azioni che accendono macchine a pagamento partono solo con --yes. */
  protected def requireYes(yes: Boolean, what: String): Unit =
    if (!yes) {
      System.out.println(ANSI_YELLOW + what + " Ripeti il comando con --yes per confermare." + ANSI_RESET)
      sys.exit(2)
    }
}

// ── api: qualunque operazione ────────────────────────────────────────────────

@Command(name = "api", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array(
    "Chiama una qualunque operazione dell'API (elenco: https://api.webrobot.eu/api/openapi.json).",
    "  webrobot api GET /projects",
    "  webrobot api GET /credits/usage -q limit=20",
    "  webrobot api POST /agentic/start --json '{\"profileId\": 12}'",
    "  webrobot api POST /projects --json @progetto.json"))
class RunApiCommand extends ApiCallCommand {

  @Parameters(index = "0", paramLabel = "METODO", description = Array("GET | POST | PUT | PATCH | DELETE"))
  private var method: String = ""
  @Parameters(index = "1", paramLabel = "PERCORSO", description = Array("percorso, con o senza /webrobot/api"))
  private var path: String = ""
  @Option(names = Array("-q", "--query"), paramLabel = "nome=valore", description = Array("parametro della query, ripetibile"))
  private var query: Array[String] = Array.empty
  @Option(names = Array("--json"), description = Array("corpo JSON, oppure @file"))
  private var body: String = ""

  override protected def call(): JsonNode = {
    val m = method.toUpperCase
    if (!Set("GET", "POST", "PUT", "PATCH", "DELETE")(m)) throw new IllegalArgumentException("metodo non valido: " + method)
    val p = "/" + path.stripPrefix("/").stripPrefix("webrobot/api").stripPrefix("/")
    val pairs = query.toSeq.map { q =>
      val i = q.indexOf('=')
      if (i < 1) throw new IllegalArgumentException("--query vuole nome=valore: " + q)
      q.substring(0, i) -> q.substring(i + 1)
    }
    val payload = if (body.nonEmpty) json(body) else if (m == "GET" || m == "DELETE") null else emptyBody()
    request(m, p, pairs, payload)
  }
}

// ── credits ──────────────────────────────────────────────────────────────────

@Command(name = "balance", description = Array("Saldo dei crediti (GET /credits/balance)."))
class RunCreditsBalanceCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/credits/balance")
}

@Command(name = "packs", description = Array("Pacchetti di crediti acquistabili (GET /credits/packs)."))
class RunCreditsPacksCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/credits/packs")
}

@Command(name = "usage", description = Array("Movimenti dei crediti (GET /credits/usage)."))
class RunCreditsUsageCommand extends ApiCallCommand {
  @Option(names = Array("--limit"), description = Array("numero di movimenti (default: ${DEFAULT-VALUE})"))
  private var limit: Int = 50
  override protected def call(): JsonNode = request("GET", "/credits/usage", Seq("limit" -> limit))
}

@Command(name = "storage", description = Array("Spazio occupato e suo costo (GET /credits/storage)."))
class RunCreditsStorageCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/credits/storage")
}

@Command(name = "vm-sizes", description = Array("Taglie delle macchine e costo orario (GET /credits/vm-sizes)."))
class RunCreditsVmSizesCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/credits/vm-sizes")
}

@Command(name = "checkout", sortOptions = false,
  description = Array("Crea la pagina di pagamento di un pacchetto (POST /credits/checkout): si paga aprendola nel browser."))
class RunCreditsCheckoutCommand extends ApiCallCommand {
  @Option(names = Array("-p", "--pack"), required = true, description = Array("id del pacchetto, da `credits packs`"))
  private var pack: String = ""
  override protected def call(): JsonNode = request("POST", "/credits/checkout", Seq("packId" -> pack), emptyBody())
}

@Command(name = "credits", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array("Crediti: saldo, pacchetti, consumi, costo delle macchine."),
  subcommands = Array(classOf[RunCreditsBalanceCommand], classOf[RunCreditsPacksCommand], classOf[RunCreditsUsageCommand],
    classOf[RunCreditsStorageCommand], classOf[RunCreditsVmSizesCommand], classOf[RunCreditsCheckoutCommand]))
class RunCreditsCommand extends Runnable {
  def run(): Unit = System.err.println("Uso: webrobot credits <balance|packs|usage|storage|vm-sizes|checkout>")
}

// ── models: modelli a pesi aperti serviti su GPU ─────────────────────────────

@Command(name = "options", description = Array("GPU, prezzi e modi disponibili (GET /llm-gateway/options)."))
class RunModelOptionsCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/llm-gateway/options")
}

@Command(name = "list", description = Array("Modelli in servizio (GET /llm-gateway/deployments)."))
class RunModelListCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/llm-gateway/deployments")
}

@Command(name = "usage", description = Array("Uso dei modelli serviti (GET /llm-gateway/usage)."))
class RunModelUsageCommand extends ApiCallCommand {
  @Option(names = Array("--hours"), description = Array("ultime ore (default: ${DEFAULT-VALUE})"))
  private var hours: Int = 24
  override protected def call(): JsonNode = request("GET", "/llm-gateway/usage", Seq("hours" -> hours))
}

@Command(name = "serve", sortOptions = false,
  description = Array("Mette in servizio un modello su GPU (POST /llm-gateway/deployments). La GPU si paga a ore."))
class RunModelServeCommand extends ApiCallCommand {
  @Option(names = Array("--json"), required = true, description = Array(
    "corpo JSON, oppure @file. Campi e valori ammessi: `webrobot models options`"))
  private var body: String = ""
  @Option(names = Array("--yes"), description = Array("conferma l'accensione della GPU"))
  private var yes: Boolean = false
  override protected def call(): JsonNode = {
    val payload = json(body)
    requireYes(yes, "Questo comando accende una GPU che si paga a ore finché resta in servizio.")
    request("POST", "/llm-gateway/deployments", Nil, payload)
  }
}

@Command(name = "stop", description = Array("Ferma un modello e la sua GPU (DELETE /llm-gateway/deployments/{id})."))
class RunModelStopCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id del servizio, da `models list`"))
  private var id: String = ""
  override protected def call(): JsonNode = request("DELETE", "/llm-gateway/deployments/" + enc(id))
}

@Command(name = "models", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array("Modelli a pesi aperti in servizio su GPU."),
  subcommands = Array(classOf[RunModelOptionsCommand], classOf[RunModelListCommand], classOf[RunModelServeCommand],
    classOf[RunModelStopCommand], classOf[RunModelUsageCommand]))
class RunModelsCommand extends Runnable {
  def run(): Unit = System.err.println("Uso: webrobot models <options|list|serve|stop|usage>")
}

// ── fine-tuning ──────────────────────────────────────────────────────────────

@Command(name = "list", description = Array("Addestramenti (GET /fine-tuning)."))
class RunFineTuningListCommand extends ApiCallCommand {
  @Option(names = Array("--limit"), description = Array("numero massimo (default: ${DEFAULT-VALUE})"))
  private var limit: Int = 20
  override protected def call(): JsonNode = request("GET", "/fine-tuning", Seq("limit" -> limit))
}

@Command(name = "status", description = Array("Stato, costo e valutazione di un addestramento (GET /fine-tuning/{id})."))
class RunFineTuningStatusCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id dell'addestramento"))
  private var id: String = ""
  override protected def call(): JsonNode = request("GET", "/fine-tuning/" + enc(id))
}

@Command(name = "start", sortOptions = false,
  description = Array("Avvia un addestramento creato con `manifest apply` (kind: FineTuning) (POST /fine-tuning/{id}/start)."))
class RunFineTuningStartCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id dell'addestramento"))
  private var id: String = ""
  @Option(names = Array("--yes"), description = Array("conferma l'accensione della GPU"))
  private var yes: Boolean = false
  override protected def call(): JsonNode = {
    requireYes(yes, "Questo comando accende una GPU a pagamento, fino al tetto di spesa del manifest.")
    request("POST", "/fine-tuning/" + enc(id) + "/start", Nil, emptyBody())
  }
}

@Command(name = "cancel", description = Array("Ferma un addestramento (POST /fine-tuning/{id}/cancel)."))
class RunFineTuningCancelCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id dell'addestramento"))
  private var id: String = ""
  override protected def call(): JsonNode = request("POST", "/fine-tuning/" + enc(id) + "/cancel", Nil, emptyBody())
}

@Command(name = "fine-tuning", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array("Addestramento di modelli a pesi aperti sui propri dati."),
  subcommands = Array(classOf[RunFineTuningListCommand], classOf[RunFineTuningStatusCommand],
    classOf[RunFineTuningStartCommand], classOf[RunFineTuningCancelCommand]))
class RunFineTuningCommand extends Runnable {
  def run(): Unit = System.err.println("Uso: webrobot fine-tuning <list|status|start|cancel>")
}

// ── chat: la chat dedicata dell'organizzazione ───────────────────────────────

@Command(name = "quote", description = Array("Macchina della chat e costo orario (GET /tenant-chat/machine/quote)."))
class RunChatQuoteCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/tenant-chat/machine/quote")
}

@Command(name = "list", description = Array("Chat attive (GET /tenant-chat)."))
class RunChatListCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/tenant-chat")
}

@Command(name = "status", description = Array("Stato e indirizzo di una chat (GET /tenant-chat/{id})."))
class RunChatStatusCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("identificativo della chat, es. org-12"))
  private var id: String = ""
  override protected def call(): JsonNode = request("GET", "/tenant-chat/" + enc(id))
}

@Command(name = "create", sortOptions = false,
  description = Array("Attiva la chat su una macchina dedicata (POST /tenant-chat). Serve una chiave Anthropic tra le credenziali."))
class RunChatCreateCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("identificativo della chat, es. org-12"))
  private var id: String = ""
  @Option(names = Array("-p", "--profile"), required = true, description = Array("id del profilo agente, da `agentic profiles`"))
  private var profile: Int = 0
  @Option(names = Array("--vm-count"), description = Array("numero di macchine (default: ${DEFAULT-VALUE})"))
  private var vmCount: Int = 1
  @Option(names = Array("--yes"), description = Array("conferma l'accensione della macchina"))
  private var yes: Boolean = false
  override protected def call(): JsonNode = {
    requireYes(yes, "Questo comando accende una macchina che si paga a ore finché la chat resta attiva: vedi `chat quote`.")
    val body = emptyBody()
    body.put("tenantId", id).put("profileId", profile).put("vmCount", vmCount)
    request("POST", "/tenant-chat", Nil, body)
  }
}

@Command(name = "delete", description = Array("Spegne la chat ed elimina la sua macchina (DELETE /tenant-chat/{id})."))
class RunChatDeleteCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("identificativo della chat, es. org-12"))
  private var id: String = ""
  override protected def call(): JsonNode = request("DELETE", "/tenant-chat/" + enc(id))
}

@Command(name = "chat", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array("Chat dedicata dell'organizzazione."),
  subcommands = Array(classOf[RunChatQuoteCommand], classOf[RunChatListCommand], classOf[RunChatStatusCommand],
    classOf[RunChatCreateCommand], classOf[RunChatDeleteCommand]))
class RunChatCommand extends Runnable {
  def run(): Unit = System.err.println("Uso: webrobot chat <quote|list|status|create|delete>")
}

// ── agentic: profili, esecuzioni, pianificazioni ─────────────────────────────

@Command(name = "profiles", description = Array("Profili agente (GET /agentic/profiles)."))
class RunAgenticProfilesCommand extends ApiCallCommand {
  override protected def columns: Seq[String] = Seq("id", "name", "version", "surface", "enabled")
  override protected def call(): JsonNode = request("GET", "/agentic/profiles")
}

@Command(name = "profile", description = Array("Un profilo agente, con la sua specifica (GET /agentic/profiles/{id})."))
class RunAgenticProfileCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id del profilo"))
  private var id: String = ""
  override protected def call(): JsonNode = request("GET", "/agentic/profiles/" + enc(id))
}

@Command(name = "run", sortOptions = false,
  description = Array("Esegue un profilo agente (POST /agentic/start). Consuma il credito del modello."))
class RunAgenticRunCommand extends ApiCallCommand {
  @Option(names = Array("-p", "--profile"), required = true, description = Array("id del profilo"))
  private var profile: Int = 0
  @Option(names = Array("--input"), paramLabel = "nome=valore", description = Array("dato in ingresso, ripetibile"))
  private var inputs: Array[String] = Array.empty
  @Option(names = Array("--json"), description = Array("altri campi della richiesta, JSON oppure @file"))
  private var extra: String = ""
  override protected def call(): JsonNode = {
    val body = if (extra.nonEmpty) json(extra).asInstanceOf[ObjectNode] else emptyBody()
    body.put("profileId", profile)
    if (inputs.nonEmpty) {
      val in = body.`with`("inputs").asInstanceOf[ObjectNode]
      inputs.foreach { s =>
        val i = s.indexOf('=')
        if (i < 1) throw new IllegalArgumentException("--input vuole nome=valore: " + s)
        in.put(s.substring(0, i), s.substring(i + 1))
      }
    }
    request("POST", "/agentic/start", Nil, body)
  }
}

@Command(name = "runs", description = Array("Ultime esecuzioni (GET /agentic/executions)."))
class RunAgenticRunsCommand extends ApiCallCommand {
  @Option(names = Array("--limit"), description = Array("numero massimo (default: ${DEFAULT-VALUE})"))
  private var limit: Int = 20
  override protected def call(): JsonNode = request("GET", "/agentic/executions", Seq("limit" -> limit))
}

@Command(name = "status", description = Array("Stato e risultato di un'esecuzione (GET /agentic/{id})."))
class RunAgenticStatusCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id dell'esecuzione"))
  private var id: String = ""
  override protected def call(): JsonNode = request("GET", "/agentic/" + enc(id))
}

@Command(name = "logs", description = Array("Log di un'esecuzione (GET /agentic/{id}/logs)."))
class RunAgenticLogsCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id dell'esecuzione"))
  private var id: String = ""
  @Option(names = Array("--tail"), description = Array("ultime righe (default: ${DEFAULT-VALUE})"))
  private var tail: Int = 200
  override protected def call(): JsonNode = request("GET", "/agentic/" + enc(id) + "/logs", Seq("tail" -> tail))
}

@Command(name = "cancel", description = Array("Ferma un'esecuzione (DELETE /agentic/{id})."))
class RunAgenticCancelCommand extends ApiCallCommand {
  @Option(names = Array("-i", "--id"), required = true, description = Array("id dell'esecuzione"))
  private var id: String = ""
  override protected def call(): JsonNode = request("DELETE", "/agentic/" + enc(id))
}

@Command(name = "schedules", description = Array("Esecuzioni pianificate (GET /agentic/schedules)."))
class RunAgenticSchedulesCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/agentic/schedules")
}

@Command(name = "schedule", sortOptions = false, description = Array("Pianifica un profilo (POST /agentic/schedule)."))
class RunAgenticScheduleCommand extends ApiCallCommand {
  @Option(names = Array("-n", "--name"), required = true, description = Array("nome della pianificazione"))
  private var name: String = ""
  @Option(names = Array("-c", "--cron"), required = true, description = Array("espressione cron, es. \"0 3 * * *\""))
  private var cron: String = ""
  @Option(names = Array("-p", "--profile"), required = true, description = Array("id del profilo"))
  private var profile: Int = 0
  override protected def call(): JsonNode = {
    val body = emptyBody()
    body.put("name", name).put("cronExpr", cron).put("startRequestJson", emptyBody().put("profileId", profile).toString).put("enabled", true)
    request("POST", "/agentic/schedule", Nil, body)
  }
}

@Command(name = "schedule-pause", description = Array("Sospende una pianificazione (POST /agentic/schedule/{nome}/pause)."))
class RunAgenticSchedulePauseCommand extends ApiCallCommand {
  @Option(names = Array("-n", "--name"), required = true, description = Array("nome della pianificazione"))
  private var name: String = ""
  override protected def call(): JsonNode = request("POST", "/agentic/schedule/" + enc(name) + "/pause", Nil, emptyBody())
}

@Command(name = "schedule-resume", description = Array("Riattiva una pianificazione (POST /agentic/schedule/{nome}/resume)."))
class RunAgenticScheduleResumeCommand extends ApiCallCommand {
  @Option(names = Array("-n", "--name"), required = true, description = Array("nome della pianificazione"))
  private var name: String = ""
  override protected def call(): JsonNode = request("POST", "/agentic/schedule/" + enc(name) + "/resume", Nil, emptyBody())
}

@Command(name = "schedule-delete", description = Array("Elimina una pianificazione (DELETE /agentic/schedule/{nome})."))
class RunAgenticScheduleDeleteCommand extends ApiCallCommand {
  @Option(names = Array("-n", "--name"), required = true, description = Array("nome della pianificazione"))
  private var name: String = ""
  override protected def call(): JsonNode = request("DELETE", "/agentic/schedule/" + enc(name))
}

@Command(name = "agentic", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array("Agenti AI: profili, esecuzioni, pianificazioni."),
  subcommands = Array(classOf[RunAgenticProfilesCommand], classOf[RunAgenticProfileCommand], classOf[RunAgenticRunCommand],
    classOf[RunAgenticRunsCommand], classOf[RunAgenticStatusCommand], classOf[RunAgenticLogsCommand], classOf[RunAgenticCancelCommand],
    classOf[RunAgenticSchedulesCommand], classOf[RunAgenticScheduleCommand], classOf[RunAgenticSchedulePauseCommand],
    classOf[RunAgenticScheduleResumeCommand], classOf[RunAgenticScheduleDeleteCommand]))
class RunAgenticCommand extends Runnable {
  def run(): Unit = System.err.println(
    "Uso: webrobot agentic <profiles|profile|run|runs|status|logs|cancel|schedules|schedule|schedule-pause|schedule-resume|schedule-delete>")
}

// ── apps: app verticali ──────────────────────────────────────────────────────

@Command(name = "list", description = Array("App dell'organizzazione (GET /vertical-apps)."))
class RunAppsListCommand extends ApiCallCommand {
  override protected def columns: Seq[String] = Seq("slug", "name", "status", "host")
  override protected def call(): JsonNode = request("GET", "/vertical-apps")
}

@Command(name = "get", description = Array("Una app, con il suo manifest (GET /vertical-apps/{slug})."))
class RunAppsGetCommand extends ApiCallCommand {
  @Option(names = Array("-s", "--slug"), required = true, description = Array("nome della app"))
  private var slug: String = ""
  override protected def call(): JsonNode = request("GET", "/vertical-apps/" + enc(slug))
}

@Command(name = "catalog", description = Array("App pronte da installare (GET /vertical-catalog)."))
class RunAppsCatalogCommand extends ApiCallCommand {
  override protected def call(): JsonNode = request("GET", "/vertical-catalog")
}

@Command(name = "apps", mixinStandardHelpOptions = true, sortOptions = false,
  description = Array("App verticali dell'App Builder."),
  subcommands = Array(classOf[RunAppsListCommand], classOf[RunAppsGetCommand], classOf[RunAppsCatalogCommand]))
class RunAppsCommand extends Runnable {
  def run(): Unit = System.err.println("Uso: webrobot apps <list|get|catalog>")
}
