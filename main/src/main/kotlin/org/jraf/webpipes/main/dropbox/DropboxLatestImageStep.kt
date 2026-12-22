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

package org.jraf.webpipes.main.dropbox

import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.FolderMetadata
import com.dropbox.core.v2.sharing.ListSharedLinksResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jraf.webpipes.api.Step
import org.jraf.webpipes.engine.recipe.RecipeExecutor
import org.jraf.webpipes.engine.util.jsonObject
import org.jraf.webpipes.engine.util.plus
import org.jraf.webpipes.engine.util.string
import java.util.Date

class DropboxLatestImageStep : Step {
  override suspend fun execute(context: JsonObject): JsonObject {
    val appKey: String = context.jsonObject(RecipeExecutor.KEY_ENVIRONMENT_VARIABLES).string("dropboxAppKey")
    val appSecret: String = context.jsonObject(RecipeExecutor.KEY_ENVIRONMENT_VARIABLES).string("dropboxAppSecret")
    val refreshToken: String = context.jsonObject(RecipeExecutor.KEY_ENVIRONMENT_VARIABLES).string("dropboxRefreshToken")
    val folder: String = context.string("folder")
    val url = getDropboxLatestImageUrl(
      appKey = appKey,
      appSecret = appSecret,
      refreshToken = refreshToken,
      folder = folder,
    )

    val resultJson = buildJsonObject {
      put("url", url)
    }

    return context + ("text" to resultJson.toString())
  }

  private fun getDropboxLatestImageUrl(
    appKey: String,
    appSecret: String,
    refreshToken: String,
    folder: String,
  ): String {
    val client = getDropboxClient(appKey, appSecret, refreshToken)
    var listFolderResult = client.files().listFolder(folder)
    val filesWithDates = mutableMapOf<FileMetadata, Date>()

    // First pass: collect all files with their dates
    while (true) {
      for (metadata in listFolderResult.getEntries()) {
        // Ignore folders
        if (metadata is FolderMetadata) continue
        val fileMetadata = metadata as FileMetadata
        filesWithDates[fileMetadata] = fileMetadata.serverModified
      }

      // Handle pagination
      if (!listFolderResult.hasMore) {
        break
      }
      listFolderResult = client.files().listFolderContinue(listFolderResult.cursor)
    }

    // Find the most recent file
    val (mostRecentFile, _) = filesWithDates
      .maxByOrNull { it.value }
      ?: throw Exception("No files found in Dropbox folder")

    // Get or create a link for the most recent file
    val listSharedLinksResult: ListSharedLinksResult = client.sharing().listSharedLinksBuilder()
      .withPath(mostRecentFile.pathLower)
      .withDirectOnly(true)
      .start()
    var sharedLink = listSharedLinksResult.getLinks().firstOrNull()?.url
    if (sharedLink == null) {
      sharedLink = client.sharing().createSharedLinkWithSettings(mostRecentFile.pathLower).url
    }

    return sharedLink.replace("dl=0", "dl=1")
  }
}
