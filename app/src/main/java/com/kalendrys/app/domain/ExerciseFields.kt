package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.SavedExercise

/**
 * Os campos de UM exercício, como o diálogo do editor os entrega: nome, séries, repetições, carga
 * (texto livre), descanso em segundos e o guia "Como fazer" (v1.12.0, ADR-0004 4.1). Sem rotina,
 * posição nem criação: é o que o rascunho da rotina nova guarda (v1.10.0, ADR-0002 16.10.5) e o que
 * um exercício salvo copia.
 *
 * [normalized] é a regra única de gravação (a mesma de sempre do
 * [com.kalendrys.app.data.repository.ExerciseRepository]): nome aparado, séries e repetições no
 * mínimo 1, carga em branco vira sem carga, descanso negativo vira sem descanso e o guia é aparado
 * (em branco vira vazio); a chave do catálogo do guia em branco vira nula (automático pelo nome; ADR-0005
 * 14.15 e 14.20, nota 1: vazio seria "chave desconhecida" para a regra). Lógica pura.
 *
 * É por aqui que o guia passa do salvo para o exercício da rotina, da rotina para a cópia (Duplicar) e
 * de volta para um salvo: [of] leva o guia, [toItem] o grava.
 */
data class ExerciseFields(
    val name: String,
    val sets: Int,
    val reps: Int,
    val load: String? = null,
    val restSeconds: Int? = null,
    /** "Como fazer": texto livre; vazio = sem guia. Há chamadas posicionais até aqui. */
    val guide: String = "",
    /**
     * Chave do catálogo do guia ilustrado (v1.13.0, ADR-0005 14.15): nulo = automático pelo nome. DEPOIS de
     * [guide] e sempre passada PELO NOME.
     */
    val catalogKey: String? = null,
) {
    /** Sem nome não grava (o diálogo nem libera o confirmar). */
    val isValid: Boolean get() = name.isNotBlank()

    fun normalized(): ExerciseFields = ExerciseFields(
        name = name.trim(),
        sets = sets.coerceAtLeast(1),
        reps = reps.coerceAtLeast(1),
        load = load?.trim()?.takeIf { it.isNotEmpty() },
        restSeconds = restSeconds?.takeIf { it >= 0 },
        guide = guide.trim(),
        catalogKey = catalogKey?.trim()?.takeIf { it.isNotEmpty() },
    )

    /** O exercício da rotina [routineId] na posição [position], já normalizado. */
    fun toItem(routineId: Long, position: Int, createdAt: Long): ExerciseItem = normalized().let {
        ExerciseItem(
            routineId = routineId,
            name = it.name,
            sets = it.sets,
            reps = it.reps,
            load = it.load,
            restSeconds = it.restSeconds,
            position = position,
            createdAt = createdAt,
            guide = it.guide,
            catalogKey = it.catalogKey,
        )
    }

    companion object {
        fun of(item: ExerciseItem): ExerciseFields = ExerciseFields(
            name = item.name, sets = item.sets, reps = item.reps, load = item.load, restSeconds = item.restSeconds, guide = item.guide,
            catalogKey = item.catalogKey,
        )

        /** Os campos de um salvo, com o guia: aplicar um salvo copia o guia junto (ADR-0004 3). */
        fun of(saved: SavedExercise): ExerciseFields = ExerciseFields(
            name = saved.name, sets = saved.sets, reps = saved.reps, load = saved.load, restSeconds = saved.restSeconds, guide = saved.guide,
            catalogKey = saved.catalogKey,
        )
    }
}
