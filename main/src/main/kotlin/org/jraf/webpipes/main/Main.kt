/*
 * This source is part of the
 *      _____  ___   ____
 *  __ / / _ \/ _ | / __/___  _______ _
 * / // / , _/ __ |/ _/_/ _ \/ __/ _ `/
 * \___/_/|_/_/ |_/_/ (_)___/_/  \_, /
 *                              /___/
 * repository.
 *
 * Copyright (C) 2024-present Benoit 'BoD' Lubek (BoD@JRAF.org)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

@file:OptIn(ExperimentalApi::class)

package org.jraf.webpipes.main

import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.kotlin.ExperimentalApi
import io.opentelemetry.kotlin.toOtelKotlinApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jraf.webpipes.engine.execute.LocalStepExecutor
import org.jraf.webpipes.engine.recipe.RecipeExecutor
import org.jraf.webpipes.engine.util.classLogger
import org.jraf.webpipes.engine.util.setGlobalOpenTelemetry
import org.jraf.webpipes.server.RequestParams
import org.jraf.webpipes.server.Server

class Main {
  init {
    setGlobalOpenTelemetry(GlobalOpenTelemetry.getOrNoop().toOtelKotlinApi())
  }

  private val logger = classLogger()
  private val recipeExecutor = RecipeExecutor()

  fun start() {
    logger.info("Starting server")
    Server(
      recipeExecutor = { requestParams ->
        runCatching { executeRecipe(requestParams) }
          .onFailure {
            if (it is CancellationException) {
              currentCoroutineContext().ensureActive()
            }
            logger.warn("Recipe execution failed", it)
          }
          .getOrNull()
      },
      stepExecutor = { path, context ->
        runCatching { LocalStepExecutor(path).execute(context) }
          .onFailure {
            if (it is CancellationException) {
              currentCoroutineContext().ensureActive()
            }
            logger.warn("Step execution failed", it)
          }
          .getOrNull()
      },
    ).start()
  }

  private suspend fun executeRecipe(requestParams: RequestParams): Pair<String, String> {
    val executionResult = recipeExecutor.executeRecipe(
      recipeId = requestParams.recipeId,
      requestUrl = requestParams.requestUrl,
      queryParams = requestParams.queryParams,
    )
    return executionResult.body to executionResult.contentType
  }
}

fun main() {
  Main().start()
}
