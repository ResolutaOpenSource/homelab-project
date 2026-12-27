package com.rackpocket.app.core.connector

import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.svc.beszel.BeszelConnector
import com.rackpocket.app.svc.gitea.GiteaConnector
import com.rackpocket.app.svc.jellyfin.JellyfinConnector
import com.rackpocket.app.svc.pihole.PiholeConnector
import com.rackpocket.app.svc.portainer.PortainerConnector

object Connectors {
    val all: List<Connector> = listOf(
        PortainerConnector,
        PiholeConnector,
        BeszelConnector,
        GiteaConnector,
        JellyfinConnector,
    )

    fun of(kind: ServiceKind): Connector = all.first { it.kind == kind }
}
