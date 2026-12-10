/*
 * BoomListener - Android music player
 * Copyright (C) 2026 rilclesaraiva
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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.boomlistener.feature.tageditor

import com.boomlistener.core.model.TrackTags
import java.text.Normalizer

/*
 * Descrições para o registro TEMPORÁRIO "tags" (Ajustes → Sistema → Diagnóstico; sai antes de qualquer release).
 * A política de privacidade promete registro sem títulos, artistas nem locais de arquivo: por isso os textos
 * (título, artista, álbum, artista do álbum, letra) saem só como tamanho e como o tipo de diferença
 * (caixa, acentos, espaços, outro). Só número de faixa/disco, ano e gênero saem com o valor.
 */

/** Como [a] difere de [b]: "igual", "caixa", "espaços", "acentos" ou "outro". */
internal fun diffKind(a: String, b: String): String {
    if (a == b) return "igual"
    if (a.equals(b, ignoreCase = true)) return "caixa"
    fun squash(s: String) = s.trim().replace(Regex("\\s+"), " ")
    if (squash(a) == squash(b)) return "espaços"
    fun fold(s: String) = Normalizer.normalize(squash(s), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    if (fold(a) == fold(b)) return "acentos"
    return "outro"
}

/** Tamanho e peso de uma capa: "500x500 12KB", ou "sem". */
internal fun describeCover(bytes: ByteArray?): String {
    if (bytes == null) return "sem"
    val size = imageSize(bytes)?.let { "${it.first}x${it.second}" } ?: "?"
    return "$size ${bytes.size / 1024}KB"
}

/** O que há nas tags, sem nomes: tamanhos dos textos e os valores de faixa, disco, ano e gênero. */
internal fun describeTags(t: TrackTags): String =
    "título=${t.title.length} artista=${t.artist.length} álbum=${t.album.length} art.álbum=${t.albumArtist.length} " +
        "ano='${t.year}' gênero='${t.genre}' faixa='${t.trackNumber}'/'${t.trackTotal}' disco='${t.discNumber}'/'${t.discTotal}' " +
        "letra=${t.lyrics.length}"

/** As diferenças entre [a] e [b], campo a campo (vazio = iguais). Texto: tipo de diferença e tamanhos; números e gênero: valores. */
internal fun diffTags(a: TrackTags, b: TrackTags): List<String> = buildList {
    fun text(name: String, x: String, y: String) {
        if (x != y) add("$name[${diffKind(x, y)} ${x.length}→${y.length}]")
    }
    fun value(name: String, x: String, y: String) {
        if (x != y) add("$name '$x'→'$y'")
    }
    text("título", a.title, b.title)
    text("artista", a.artist, b.artist)
    text("álbum", a.album, b.album)
    text("art.álbum", a.albumArtist, b.albumArtist)
    value("ano", a.year, b.year)
    value("gênero", a.genre, b.genre)
    value("faixa", a.trackNumber, b.trackNumber)
    value("total", a.trackTotal, b.trackTotal)
    value("disco", a.discNumber, b.discNumber)
    value("discos", a.discTotal, b.discTotal)
    text("letra", a.lyrics, b.lyrics)
}
