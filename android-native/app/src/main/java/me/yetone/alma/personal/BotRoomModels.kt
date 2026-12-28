package me.yetone.alma.personal

import me.yetone.alma.chat.ModelInfo
import me.yetone.alma.chat.shortModelName

/** Which model each bot of a room answers with, in the order the computer
 *  picks it (server-go botTurnModel): the bot's own, else the room's, else the
 *  default one (port of BotRoomModels.swift). */
object BotRoomModels {
    fun key(bot: String?, room: String?, fallback: String?): String? =
        listOf(bot, room, fallback).firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }

    /** The model's name as the pickers write it. A bot's own model may be
     *  typed without its provider: it is then the one model of that id. */
    fun name(key: String, models: List<ModelInfo>): String {
        models.firstOrNull { it.id == key }?.let { return it.name }
        models.filter { it.modelId == key }.singleOrNull()?.let { return it.name }
        return shortModelName(key.substringAfter(':'))
    }

    /** The line under a member's name. */
    fun caption(slug: String, role: String?, model: String?): String =
        listOfNotNull("@$slug", role, model).joinToString(" · ")
}
