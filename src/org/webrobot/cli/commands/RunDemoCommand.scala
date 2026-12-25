package org.webrobot.cli.commands

import com.fasterxml.jackson.databind.ObjectMapper
import eu.webrobot.openapi.client.ApiClient
import org.apache.commons.io.IOUtils
import org.webrobot.cli.openapi.{JsonCliUtil, OpenApiHttp}
import picocli.CommandLine.{Command, Option => Opt, Parameters}

import java.io.File
import java.net.{HttpURLConnection, URL, URLEncoder}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

// ─── shared helpers ───────────────────────────────────────────────────────────

/**
 * Demo endpoints are public — no Authorization header required. We still send
 * one when configured so authenticated users get attributed correctly
 * server-side (e.g. for usage logging on upload-dataset).
 *
 * Helpers take explicit primitives (basePath, ObjectMapper, authHeader) so
 * they can live outside BaseSubCommand without piercing its protected members.
 */
private object DemoHttp {
  def encode(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8)

  def stripTrailingSlash(b: String): String =
    if (b == null) "" else if (b.endsWith("/")) b.dropRight(1) else b

  /** Read a JSON file or inline JSON string. `null`/empty returns null. */
  def readJsonBody(mapper: ObjectMapper, value: String): AnyRef = {
    if (value == null || value.trim.isEmpty) return null
    val trimmed = value.trim
    val raw =
      if (trimmed.startsWith("@")) {
        new String(Files.readAllBytes(Paths.get(trimmed.substring(1))), StandardCharsets.UTF_8)
      } else if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        trimmed
      } else if (new File(trimmed).isFile) {
        new String(Files.readAllBytes(Paths.get(trimmed)), StandardCharsets.UTF_8)
      } else {
        trimmed
      }
    mapper.readValue(raw, classOf[Object])
  }

  /** Raw GET — returns (status, bytes, content-type). Used for non-JSON responses (proxy HTML, static assets). */
  def getRaw(basePath: String, authHeader: String, path: String,
             query: Map[String, String] = Map.empty): (Int, Array[Byte], String) = {
    val qs =
      if (query.isEmpty) ""
      else {
        val parts = query.collect { case (k, v) if v != null && v.nonEmpty => s"$k=${encode(v)}" }
        if (parts.isEmpty) "" else "?" + parts.mkString("&")
      }
    val url = new URL(stripTrailingSlash(basePath) + path + qs)
    val conn = url.openConnection().asInstanceOf[HttpURLConnection]
    conn.setRequestMethod("GET")
    conn.setConnectTimeout(15000)
    conn.setReadTimeout(60000)
    if (authHeader != null && authHeader.nonEmpty) conn.setRequestProperty("Authorization", authHeader)
    val code = conn.getResponseCode
    val stream = if (code >= 200 && code < 300) conn.getInputStream else conn.getErrorStream
    val bytes = if (stream != null) IOUtils.toByteArray(stream) else Array.emptyByteArray
    val ctype = Option(conn.getContentType).getOrElse("application/octet-stream")
    (code, bytes, ctype)
  }
}

// ─── run flow ─────────────────────────────────────────────────────────────────

@Command(name = "list", description = Array("Elenca le pipeline demo disponibili sul plugin."))
class DemoListCommand extends BaseSubCommand {
  override def startRun(): Unit = {
    this.init()
    val node = OpenApiHttp.getJson(apiClient(), "/webrobot/api/demo/list")
    JsonCliUtil.printJson(node)
  }
}

@Command(name = "info", description = Array("Mostra info di build/runtime del plugin demo."))
class DemoInfoCommand extends BaseSubCommand {
  override def startRun(): Unit = {
    this.init()
    val node = OpenApiHttp.getJson(apiClient(), "/webrobot/api/demo/info")
    JsonCliUtil.printJson(node)
  }
}

@Command(name = "catalog-stages", description = Array("Elenca gli stage del catalogo demo (filtri lato server)."))
class DemoCatalogStagesCommand extends BaseSubCommand {
  @Opt(names = Array("--search"), description = Array("Filtro libero (nome/descrizione)."))
  private var search: String = ""

  override def startRun(): Unit = {
    this.init()
    val q = if (search.nonEmpty) "?search=" + DemoHttp.encode(search) else ""
    val node = OpenApiHttp.getJson(apiClient(), "/webrobot/api/demo/catalog/stages" + q)
    JsonCliUtil.printJson(node)
  }
}

@Command(name = "execute", description = Array("Avvia una pipeline demo: webrobot demo execute <pipeline-name>."))
class DemoExecuteCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("Nome pipeline demo (es. 01-static-books)."))
  private var pipelineName: String = _

  @Opt(names = Array("--body", "-b"),
       description = Array("JSON inline, '@file.json', o path file (default: {})."))
  private var body: String = ""

  @Opt(names = Array("--follow", "-f"), description = Array("Polla lo stato fino a terminazione."))
  private var follow: Boolean = false

  override def startRun(): Unit = {
    this.init()
    val payload = Option(DemoHttp.readJsonBody(apiClient().getObjectMapper, body)).getOrElse(new java.util.HashMap[String, Object]())
    val path    = "/webrobot/api/demo/execute/" + apiClient().escapeString(pipelineName)
    val node    = OpenApiHttp.postJson(apiClient(), path, payload)
    JsonCliUtil.printJson(node)

    if (follow) {
      val execId = extractJsonField(node, "executionId", "execution_id", "id")
      if (execId != null && execId.nonEmpty) {
        followDemoExecution(execId)
      } else {
        System.out.println(s"  ${ANSI_YELLOW}(--follow: executionId non trovato nella risposta)${ANSI_RESET}")
      }
    }
  }

  private val TERMINAL = Set("COMPLETED", "FAILED", "ERROR", "CANCELLED", "CANCELED", "STOPPED", "ABORTED")

  private def followDemoExecution(execId: String): Unit = {
    val statusPath = "/webrobot/api/demo/executions/" + apiClient().escapeString(execId) + "/status"
    System.out.println(s"  ${ANSI_CYAN}execution-id: $execId${ANSI_RESET}")
    var lastStatus = ""
    var dots       = 0
    var running    = true
    while (running) {
      Thread.sleep(5000)
      try {
        val n = OpenApiHttp.getJson(apiClient(), statusPath)
        val status = if (n != null) extractJsonField(n, "status", "executionStatus", "state") else ""
        if (status != null && status.nonEmpty && status != lastStatus) {
          if (lastStatus.nonEmpty) System.out.println()
          System.out.print(s"  Stato: ${ANSI_BOLD}$status${ANSI_RESET}")
          System.out.flush(); lastStatus = status; dots = 0
        } else if (status != null && status.nonEmpty) {
          dots += 1
          System.out.print("\r  Stato: " + ANSI_BOLD + status + ANSI_RESET + ("." * math.min(dots, 30)))
          System.out.flush()
        }
        if (status != null && TERMINAL.contains(status.toUpperCase)) {
          System.out.println()
          if ("COMPLETED".equalsIgnoreCase(status))
            System.out.println(s"${ANSI_GREEN}✓ Completata.${ANSI_RESET}")
          else
            System.out.println(s"${ANSI_RED}✗ Terminata: $status${ANSI_RESET}")
          running = false
        }
      } catch {
        case e: Exception =>
          System.out.println(s"\n  ${ANSI_YELLOW}(polling interrotto: ${e.getMessage})${ANSI_RESET}")
          running = false
      }
    }
  }
}

@Command(name = "status", description = Array("Stato di un'esecuzione demo."))
class DemoStatusCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("executionId restituito da `demo execute`."))
  private var executionId: String = _

  override def startRun(): Unit = {
    this.init()
    val path = "/webrobot/api/demo/executions/" + apiClient().escapeString(executionId) + "/status"
    JsonCliUtil.printJson(OpenApiHttp.getJson(apiClient(), path))
  }
}

@Command(name = "logs", description = Array("Log di un'esecuzione demo (driver/executor)."))
class DemoLogsCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("executionId."))
  private var executionId: String = _

  @Opt(names = Array("--tail", "-n"), description = Array("Righe finali (default: tutto)."))
  private var tail: Integer = null

  @Opt(names = Array("--pod-type"), description = Array("driver | executor."))
  private var podType: String = ""

  @Opt(names = Array("--executor-index"), description = Array("Indice executor (se podType=executor)."))
  private var executorIndex: Integer = null

  override def startRun(): Unit = {
    this.init()
    val q = scala.collection.mutable.ListBuffer.empty[String]
    if (tail != null)              q += s"tail=${tail}"
    if (podType.nonEmpty)          q += s"podType=${DemoHttp.encode(podType)}"
    if (executorIndex != null)     q += s"executorIndex=${executorIndex}"
    val qs   = if (q.isEmpty) "" else "?" + q.mkString("&")
    val path = "/webrobot/api/demo/executions/" + apiClient().escapeString(executionId) + "/logs" + qs
    JsonCliUtil.printJson(OpenApiHttp.getJson(apiClient(), path))
  }
}

@Command(name = "output", description = Array("Anteprima output dataset di un'esecuzione demo."))
class DemoOutputCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("executionId."))
  private var executionId: String = _

  @Opt(names = Array("--limit", "-l"), description = Array("Righe massime (default: 50)."))
  private var limit: Integer = null

  @Opt(names = Array("--dataset-id"), description = Array("Dataset specifico (default: ultimo prodotto)."))
  private var datasetId: java.lang.Long = null

  override def startRun(): Unit = {
    this.init()
    val q = scala.collection.mutable.ListBuffer.empty[String]
    if (limit != null)     q += s"limit=${limit}"
    if (datasetId != null) q += s"datasetId=${datasetId}"
    val qs   = if (q.isEmpty) "" else "?" + q.mkString("&")
    val path = "/webrobot/api/demo/executions/" + apiClient().escapeString(executionId) + "/output" + qs
    JsonCliUtil.printJson(OpenApiHttp.getJson(apiClient(), path))
  }
}

@Command(name = "cancel", description = Array("Annulla un'esecuzione demo in corso."))
class DemoCancelCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("executionId."))
  private var executionId: String = _

  override def startRun(): Unit = {
    this.init()
    val path = "/webrobot/api/demo/executions/" + apiClient().escapeString(executionId)
    JsonCliUtil.printJson(OpenApiHttp.deleteJson(apiClient(), path))
  }
}

// ─── pipeline generation ──────────────────────────────────────────────────────

@Command(name = "generate-pipeline", description = Array("Chiede al backend di generare una pipeline da prompt/contesto."))
class DemoGeneratePipelineCommand extends BaseSubCommand {
  @Opt(names = Array("--body", "-b"), required = true,
       description = Array("JSON inline, '@file.json', o path file. Es: {\"prompt\":\"scrape books.toscrape.com\"}"))
  private var body: String = ""

  override def startRun(): Unit = {
    this.init()
    val payload = DemoHttp.readJsonBody(apiClient().getObjectMapper, body)
    JsonCliUtil.printJson(OpenApiHttp.postJson(apiClient(), "/webrobot/api/demo/generate-pipeline", payload))
  }
}

@Command(name = "save-generated-pipeline", description = Array("Salva nel plugin la pipeline generata da `generate-pipeline`."))
class DemoSaveGeneratedPipelineCommand extends BaseSubCommand {
  @Opt(names = Array("--body", "-b"), required = true,
       description = Array("JSON inline, '@file.json', o path file con la pipeline generata."))
  private var body: String = ""

  override def startRun(): Unit = {
    this.init()
    val payload = DemoHttp.readJsonBody(apiClient().getObjectMapper, body)
    JsonCliUtil.printJson(OpenApiHttp.postJson(apiClient(), "/webrobot/api/demo/save-generated-pipeline", payload))
  }
}

@Command(name = "reload-pipelines", description = Array("Ricarica il catalogo pipeline dal disco del plugin."))
class DemoReloadPipelinesCommand extends BaseSubCommand {
  override def startRun(): Unit = {
    this.init()
    JsonCliUtil.printJson(OpenApiHttp.postJson(apiClient(), "/webrobot/api/demo/reload-pipelines", new java.util.HashMap[String, Object]()))
  }
}

// ─── upload dataset (multipart) ───────────────────────────────────────────────

@Command(name = "upload-dataset", description = Array("Carica un CSV come input per una pipeline demo."))
class DemoUploadDatasetCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("Nome pipeline demo."))
  private var pipelineName: String = _

  @Opt(names = Array("--file", "-f"), required = true, description = Array("Path al file CSV da caricare."))
  private var file: String = _

  override def startRun(): Unit = {
    this.init()
    val csv = new File(file)
    if (!csv.isFile) throw new IllegalArgumentException(s"File non trovato: $file")
    val bytes = Files.readAllBytes(csv.toPath)

    val boundary = "----WebRobotCli" + System.currentTimeMillis()
    val body = new java.io.ByteArrayOutputStream()
    val h = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" +
      csv.getName + "\"\r\nContent-Type: text/csv\r\n\r\n"
    body.write(h.getBytes(StandardCharsets.UTF_8))
    body.write(bytes)
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8))

    val url  = new URL(DemoHttp.stripTrailingSlash(apiClient().getBasePath) +
      "/webrobot/api/demo/upload-dataset/" + apiClient().escapeString(pipelineName))
    val conn = url.openConnection().asInstanceOf[HttpURLConnection]
    conn.setDoOutput(true)
    conn.setRequestMethod("POST")
    conn.setRequestProperty("Content-Type", s"multipart/form-data; boundary=$boundary")
    val auth = generateAuthHeader()
    if (auth != null && auth.nonEmpty) conn.setRequestProperty("Authorization", auth)
    conn.getOutputStream.write(body.toByteArray)
    conn.getOutputStream.close()

    val code   = conn.getResponseCode
    val stream = if (code >= 200 && code < 300) conn.getInputStream else conn.getErrorStream
    val resp   = IOUtils.toString(stream, StandardCharsets.UTF_8)
    val node   = apiClient().getObjectMapper.readTree(resp)
    JsonCliUtil.printJson(node)
  }
}

// ─── wizard endpoints ─────────────────────────────────────────────────────────

/** Tutti gli endpoint wizard accettano un body JSON arbitrario (Map[String, Object] lato Jersey). */
abstract class DemoWizardJsonPost(operation: String) extends BaseSubCommand {
  @Opt(names = Array("--body", "-b"), required = true,
       description = Array("JSON inline, '@file.json', o path file."))
  protected var body: String = ""

  protected def path: String

  override def startRun(): Unit = {
    this.init()
    val payload = DemoHttp.readJsonBody(apiClient().getObjectMapper, body)
    JsonCliUtil.printJson(OpenApiHttp.postJson(apiClient(), path, payload))
  }
}

@Command(name = "wizard-cmf-open", description = Array("Apre una sessione CMF wizard."))
class DemoWizardCmfOpenCommand extends DemoWizardJsonPost("cmfOpen") {
  override protected def path = "/webrobot/api/demo/wizard/cmf/open"
}

@Command(name = "wizard-cmf-step", description = Array("Avanza la sessione CMF wizard di uno step."))
class DemoWizardCmfStepCommand extends DemoWizardJsonPost("cmfStep") {
  override protected def path = "/webrobot/api/demo/wizard/cmf/step"
}

@Command(name = "wizard-cmf-close", description = Array("Chiude una sessione CMF wizard."))
class DemoWizardCmfCloseCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("sessionId CMF."))
  private var sessionId: String = _

  override def startRun(): Unit = {
    this.init()
    val p = "/webrobot/api/demo/wizard/cmf/" + apiClient().escapeString(sessionId)
    JsonCliUtil.printJson(OpenApiHttp.deleteJson(apiClient(), p))
  }
}

@Command(name = "wizard-suggest", description = Array("Suggerisce stage a partire da un contesto."))
class DemoWizardSuggestCommand extends DemoWizardJsonPost("suggestStages") {
  override protected def path = "/webrobot/api/demo/wizard/suggest"
}

@Command(name = "wizard-infer-actions", description = Array("Inferisce azioni browser dal DOM/contesto."))
class DemoWizardInferActionsCommand extends DemoWizardJsonPost("wizardInferActions") {
  override protected def path = "/webrobot/api/demo/wizard/infer-actions"
}

@Command(name = "wizard-infer-fields", description = Array("Inferisce i field di output di una pipeline."))
class DemoWizardInferFieldsCommand extends DemoWizardJsonPost("wizardInferFields") {
  override protected def path = "/webrobot/api/demo/wizard/infer-fields"
}

@Command(name = "wizard-infer-segment", description = Array("Identifica un segmento ripetuto in pagina."))
class DemoWizardInferSegmentCommand extends DemoWizardJsonPost("wizardInferSegment") {
  override protected def path = "/webrobot/api/demo/wizard/infer-segment"
}

@Command(name = "wizard-infer-selector", description = Array("Inferisce selettori CSS/XPath dato il target."))
class DemoWizardInferSelectorCommand extends DemoWizardJsonPost("wizardInferSelector") {
  override protected def path = "/webrobot/api/demo/wizard/infer-selector"
}

@Command(name = "wizard-suggest-field-names", description = Array("Suggerisce nomi campo dai contenuti."))
class DemoWizardSuggestFieldNamesCommand extends DemoWizardJsonPost("wizardSuggestFieldNames") {
  override protected def path = "/webrobot/api/demo/wizard/suggest-field-names"
}

@Command(name = "wizard-validate", description = Array("Valida la pipeline draft prodotta dal wizard."))
class DemoWizardValidateCommand extends DemoWizardJsonPost("wizardValidate") {
  override protected def path = "/webrobot/api/demo/wizard/validate"
}

@Command(name = "wizard-proxy", description = Array("Proxy HTML server-side (per il wizard) — risponde text/html, non JSON."))
class DemoWizardProxyCommand extends BaseSubCommand {
  @Opt(names = Array("--url", "-u"), required = true, description = Array("URL da scaricare via proxy."))
  private var url: String = _

  @Opt(names = Array("--strategy"), description = Array("Strategia (es. 'plain', 'browser')."))
  private var strategy: String = ""

  @Opt(names = Array("--out", "-o"), description = Array("Salva l'HTML su file (default: stdout)."))
  private var out: String = ""

  override def startRun(): Unit = {
    this.init()
    val (code, bytes, ctype) = DemoHttp.getRaw(apiClient().getBasePath, generateAuthHeader(),
      "/webrobot/api/demo/wizard/proxy", Map("url" -> url, "strategy" -> strategy))
    if (out.nonEmpty) {
      Files.write(Paths.get(out), bytes)
      System.out.println(s"  ${ANSI_GREEN}saved ${bytes.length} bytes ($ctype) → $out (HTTP $code)${ANSI_RESET}")
    } else {
      System.out.write(bytes)
      System.out.flush()
    }
  }
}

// ─── app assets (HTML + statici) ──────────────────────────────────────────────

@Command(name = "app", description = Array("Scarica l'HTML della demo SPA."))
class DemoAppCommand extends BaseSubCommand {
  @Opt(names = Array("--out", "-o"), description = Array("Salva su file (default: stdout)."))
  private var out: String = ""

  override def startRun(): Unit = {
    this.init()
    val (code, bytes, ctype) = DemoHttp.getRaw(apiClient().getBasePath, generateAuthHeader(),
      "/webrobot/api/demo/app")
    if (out.nonEmpty) {
      Files.write(Paths.get(out), bytes)
      System.out.println(s"  ${ANSI_GREEN}saved ${bytes.length} bytes ($ctype) → $out (HTTP $code)${ANSI_RESET}")
    } else {
      System.out.write(bytes)
      System.out.flush()
    }
  }
}

@Command(name = "app-file", description = Array("Scarica un file statico della demo SPA (js/css/asset)."))
class DemoAppFileCommand extends BaseSubCommand {
  @Parameters(index = "0", description = Array("Nome file (es. app.js)."))
  private var filename: String = _

  @Opt(names = Array("--out", "-o"), description = Array("Salva su file (default: stdout)."))
  private var out: String = ""

  override def startRun(): Unit = {
    this.init()
    val path = "/webrobot/api/demo/app/" + apiClient().escapeString(filename)
    val (code, bytes, ctype) = DemoHttp.getRaw(apiClient().getBasePath, generateAuthHeader(), path)
    if (out.nonEmpty) {
      Files.write(Paths.get(out), bytes)
      System.out.println(s"  ${ANSI_GREEN}saved ${bytes.length} bytes ($ctype) → $out (HTTP $code)${ANSI_RESET}")
    } else {
      System.out.write(bytes)
      System.out.flush()
    }
  }
}

// ─── root ─────────────────────────────────────────────────────────────────────

@Command(
  name = "demo",
  description = Array(
    "Endpoint pubblici demo (/webrobot/api/demo/*) — non richiedono auth.",
    "Run flow: list | info | execute | status | logs | output | cancel",
    "Pipeline-gen: generate-pipeline | save-generated-pipeline | reload-pipelines",
    "Dataset: upload-dataset",
    "Catalog: catalog-stages",
    "Wizard: wizard-cmf-open|step|close, wizard-suggest, wizard-infer-{actions,fields,segment,selector}, wizard-suggest-field-names, wizard-validate, wizard-proxy",
    "App assets: app | app-file"
  ),
  footer = Array(
    "",
    "Esempi:",
    "  webrobot demo list",
    "  webrobot demo execute 01-static-books --follow",
    "  webrobot demo status <executionId>",
    "  webrobot demo logs   <executionId> --tail 200",
    "  webrobot demo output <executionId> --limit 20",
    "  webrobot demo upload-dataset 01-static-books --file ./input.csv",
    "  webrobot demo generate-pipeline -b '{\"prompt\":\"scrape books.toscrape.com\"}'",
    ""
  ),
  subcommands = Array(
    classOf[DemoListCommand],
    classOf[DemoInfoCommand],
    classOf[DemoCatalogStagesCommand],
    classOf[DemoExecuteCommand],
    classOf[DemoStatusCommand],
    classOf[DemoLogsCommand],
    classOf[DemoOutputCommand],
    classOf[DemoCancelCommand],
    classOf[DemoGeneratePipelineCommand],
    classOf[DemoSaveGeneratedPipelineCommand],
    classOf[DemoReloadPipelinesCommand],
    classOf[DemoUploadDatasetCommand],
    classOf[DemoWizardCmfOpenCommand],
    classOf[DemoWizardCmfStepCommand],
    classOf[DemoWizardCmfCloseCommand],
    classOf[DemoWizardSuggestCommand],
    classOf[DemoWizardInferActionsCommand],
    classOf[DemoWizardInferFieldsCommand],
    classOf[DemoWizardInferSegmentCommand],
    classOf[DemoWizardInferSelectorCommand],
    classOf[DemoWizardSuggestFieldNamesCommand],
    classOf[DemoWizardValidateCommand],
    classOf[DemoWizardProxyCommand],
    classOf[DemoAppCommand],
    classOf[DemoAppFileCommand]
  )
)
class RunDemoCommand extends Runnable {
  def run(): Unit = System.err.println(
    "Usage: webrobot demo <list|info|execute|status|logs|output|cancel|" +
    "generate-pipeline|save-generated-pipeline|reload-pipelines|upload-dataset|" +
    "catalog-stages|wizard-*|app|app-file>"
  )
}
