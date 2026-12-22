/*
 * This source is part of the
 *      _____  ___   ____
 *  __ / / _ \/ _ | / __/___  _______ _
 * / // / , _/ __ |/ _/_/ _ \/ __/ _ `/
 * \___/_/|_/_/ |_/_/ (_)___/_/  \_, /
 *                              /___/
 * repository.
 *
 * Copyright (C) 2025-present Benoit 'BoD' Lubek (BoD@JRAF.org)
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

package org.jraf.webpipes.engine.recipe

import io.opentelemetry.kotlin.ExperimentalApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import okhttp3.Response
import org.jraf.webpipes.engine.execute.StepExecutor
import org.jraf.webpipes.engine.util.classLogger
import org.jraf.webpipes.engine.util.classTracer
import org.jraf.webpipes.engine.util.httpClient
import org.jraf.webpipes.engine.util.plus
import org.jraf.webpipes.engine.util.string
import org.jraf.webpipes.engine.util.withSpan
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class RecipeExecutor {
  companion object {
    const val KEY_ENVIRONMENT_VARIABLES = "environmentVariables"
  }

  private val logger = classLogger()
  private val tracer = classTracer()

  private val recipeContexts = mutableMapOf<String, JsonObject>()

  suspend fun executeRecipe(
    recipeId: String,
    requestUrl: String,
    queryParams: Map<String, String>,
  ): ExecutionResult {
    logger.debug("Executing recipe {}", recipeId)
    return tracer.withSpan(
      "executeRecipe",
      {
        setStringAttribute("recipeId", recipeId)
      },
    ) {
      val environmentVariables = JsonObject(System.getenv().mapValues { JsonPrimitive(it.value) })
      var context = JsonObject(emptyMap()) +
        (KEY_ENVIRONMENT_VARIABLES to environmentVariables) +
        recipeContexts.getOrPut(recipeId) {
          downloadRecipe(recipeId)
        }
      recipeContexts[recipeId] = StepExecutor()
        .execute(
          context +
            ("recipeId" to recipeId) +
            ("stepId" to context.string("startStepId")) +
            ("requestUrl" to requestUrl) +
            JsonObject(queryParams.mapValues { JsonPrimitive(it.value) }),
        )
      context = recipeContexts[recipeId]!!
      val resultFieldName = context.string("resultFieldName", "text")
      ExecutionResult(
        body = context.string(resultFieldName),
        contentType = context.string("resultContentType", "text/plain"),
      )
    }
  }

  private suspend fun downloadRecipe(recipeId: String): JsonObject {
    logger.debug("Downloading recipe {}", recipeId)
    return tracer.withSpan(
      "downloadRecipe",
      {
        setStringAttribute("recipeId", recipeId)
      },
    ) {
      val request = Request.Builder().url(recipeId).build()
      val call = httpClient.newCall(request)
      val response: Response = try {
        suspendCancellableCoroutine { continuation ->
          continuation.invokeOnCancellation {
            call.cancel()
          }
          try {
            continuation.resume(call.execute())
          } catch (e: Exception) {
            continuation.resumeWithException(e)
          }
        }
      } catch (e: Exception) {
        logger.warn("Failed to download recipe $recipeId", e)
        throw e
      }

      response.use { resp ->
        val body = resp.body.string()
        Json.parseToJsonElement(body).jsonObject
      }
    }
  }

  data class ExecutionResult(
    val body: String,
    val contentType: String,
  )
}
