package org.webrobot.cli.openapi

/** Indirizzo dell'API: le operazioni stanno sotto `/api`. Le configurazioni scritte prima ne erano prive. */
object ApiEndpoint {

  val Default = "https://api.webrobot.eu/api"

  def normalize(configured: String): String = {
    val e = if (configured == null) "" else configured.trim.stripSuffix("/")
    if (e.isEmpty || e == "https://api.webrobot.eu") Default else e
  }
}
