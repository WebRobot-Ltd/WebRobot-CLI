package org.webrobot.cli

import picocli.CommandLine.{Command, Option, ScopeType}
import org.webrobot.cli.commands.{
  RunAdminCommand,
  RunApiCommand,
  RunCreditsCommand,
  RunModelsCommand,
  RunFineTuningCommand,
  RunChatCommand,
  RunAgenticCommand,
  RunAppsCommand,
  RunAgentCommand,
  RunAiProvidersCommand,
  RunAuthCommand,
  RunBillingCommand,
  RunBrowserCommand,
  RunCategoryCommand,
  RunCloudAdapterCommand,
  RunCloudCommand,
  RunCloudCredentialsCommand,
  RunConfigCommand,
  RunDatasetCommand,
  RunEanCommand,
  RunExecutionCommand,
  RunImportExportCommand,
  RunJobCommand,
  RunManifestCommand,
  RunPipelineCommand,
  RunCliCommand,
  RunDemoCommand,
  RunPluginCommand,
  RunBundleCommand,
  RunProjectCommand,
  RunPythonExtCommand,
  RunTaskCommand,
  RunWizardCommand
}

/** Radice Picocli — allineata all'OpenAPI https://api.webrobot.eu/api/openapi.json */
@Command(
  name = "webrobot",
  mixinStandardHelpOptions = true,
  version = Array("webrobot-cli 0.4.1"),
  sortOptions = false,
  description = Array(
    "CLI WebRobot — allineata all'API https://api.webrobot.eu.",
    "Endpoint: chiave `api_endpoint` in config.cfg (default https://api.webrobot.eu/api).",
    "Auth: variabile WEBROBOT_API_KEY, oppure `apikey` o `jwt` in ~/.webrobot/config.cfg o ./config.cfg."
  ),
  footer = Array(
    "",
    "Gruppi disponibili:",
    "  Wizard:            wizard agent | wizard pipeline",
    "  Manifest:          manifest | pipeline",
    "  ETL Core:          project | category | agent | job | task | execution",
    "  Dati:              dataset | cloud-credentials",
    "  Identità & accesso:auth | billing",
    "  Infrastruttura:    cloud | admin",
    "  Agenti AI e app:   agentic | apps | chat",
    "  Modelli:           models | fine-tuning",
    "  Crediti:           credits",
    "  Tutta l'API:       api <METODO> <percorso>",
    "  AI & estensioni:   ai-providers | python-ext",
    "  EAN sourcing:      ean info | ean status | ean upload | ean execute | ean query | ean images",
    "  Plugin factory:    plugin new | plugin add stage | plugin add resolver | plugin add action",
    "  Demo pubblico:     demo list | demo execute <name> --follow | demo status|logs|output <id> | demo upload-dataset",
    "  Pacchetti:         package",
    "  Configurazione:    config show | config set | config init",
    "  Browser locale:    browser status",
    "",
    "Esempi rapidi:",
    "  webrobot project list",
    "  webrobot job execute -p <projectId> -j <jobId>",
    "  webrobot task list -p <projectId> -j <jobId>",
    "  webrobot cloud-credentials list --provider hetzner",
    "  webrobot auth me",
    "  webrobot cloud spark-info",
    "  webrobot admin system-logs --level ERROR --tail 100",
    "  webrobot python-ext list -a <agentId>",
    "  webrobot ai-providers list",
    "",
    "Per help su un gruppo: webrobot <gruppo> --help"
  ),
  subcommands = Array(
    // Wizard
    classOf[RunWizardCommand],
    // Manifest
    classOf[RunManifestCommand],
    classOf[RunPipelineCommand],
    // ETL core
    classOf[RunProjectCommand],
    classOf[RunCategoryCommand],
    classOf[RunAgentCommand],
    classOf[RunJobCommand],
    classOf[RunTaskCommand],
    classOf[RunExecutionCommand],
    // Dati
    classOf[RunDatasetCommand],
    classOf[RunCloudCredentialsCommand],
    // Identità & accesso
    classOf[RunAuthCommand],
    classOf[RunBillingCommand],
    // Infrastruttura
    classOf[RunCloudCommand],
    classOf[RunAdminCommand],
    // AI & estensioni
    classOf[RunAiProvidersCommand],
    classOf[RunPythonExtCommand],
    // EAN image sourcing (legacy internal plugin)
    classOf[RunEanCommand],
    // Pacchetti
    classOf[RunImportExportCommand],
    // Plugin factory (scaffold partner plugin source trees)
    classOf[RunPluginCommand],
    // Plugin bundle distribution (package + upload aggregate ZIP)
    classOf[RunBundleCommand],
    // Cloud-provider VM-adapter management (list + status)
    classOf[RunCloudAdapterCommand],
    // CLI self-management (manage installed CLI plugin JARs)
    classOf[RunCliCommand],
    // Piattaforma: crediti, modelli, addestramento, chat, agenti AI, app, accesso diretto all'API
    classOf[RunCreditsCommand],
    classOf[RunModelsCommand],
    classOf[RunFineTuningCommand],
    classOf[RunChatCommand],
    classOf[RunAgenticCommand],
    classOf[RunAppsCommand],
    classOf[RunApiCommand],
    // Config
    classOf[RunConfigCommand],
    // Browser locale (browser-use + camoufox)
    classOf[RunBrowserCommand],
    // Demo plugin pubblico (/webrobot/api/demo/* — no auth)
    classOf[RunDemoCommand]
  )
)
class WebRobotCliCommand extends Runnable {

  /**
   * Global output format flag inherited by all subcommands. Read by RunWebRobotCli
   * after parsing and applied to the WebroCliContext's OutputFormatter.
   */
  @Option(
    names  = Array("--output"),
    scope  = ScopeType.INHERIT,
    paramLabel = "FORMAT",
    description = Array("Output format: table (default) | json | yaml")
  )
  var outputFormat: String = "table"

  override def run(): Unit = ()
}
