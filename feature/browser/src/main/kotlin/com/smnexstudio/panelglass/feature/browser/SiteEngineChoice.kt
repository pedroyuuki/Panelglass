package com.smnexstudio.panelglass.feature.browser

import com.smnexstudio.panelglass.core.model.Site

/**
 * Where an engine or model picked in the reader is saved: on the site when the reader is on a saved one (also one
 * found by its address), otherwise in the global settings.
 */
internal object SiteEngineChoice {
    enum class Target { SITE, GLOBAL }

    fun target(site: Site?): Target = if (site != null) Target.SITE else Target.GLOBAL
}
