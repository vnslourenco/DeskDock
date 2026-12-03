package com.deskdock.app.util
import java.text.Normalizer
import java.util.Locale
/**
 * Filtro de manchetes policiais e violentas (não é infalível).
 * 3.14: termos inequívocos sempre bloqueiam; termos ambíguos no futebol ("jogo de vida ou morte",
 * "guerra por vaga", "execução da jogada") só bloqueiam fora de contexto esportivo.
 */
object NewsFilter {
    private val strong=Regex("\\b(?:polici(?:a|al|ais)|crimes?|criminos[oa]s?|homicidios?|feminicidios?|assassin\\w*|executad[oa]s?|tiroteios?|chacinas?|massacres?|estupros?|estuprad\\w*|sequestros?|sequestrad\\w*|trafic\\w*|latrocinios?|roubos?|assalt\\w*|furtos?|pres[oa]s?|prisao|presidio|cadeia|faccoes?|bandidos?|matou|mataram|esfaque\\w*|suicidios?|abusos? sexuais|atentados?|terroris\\w*|corpos? encontrad\\w*|acidente fatal|balead[oa]s?|agressao|agressoes|agressor\\w*|agredid\\w*|violencia|violento|violenta|briga generalizada)\\b")
    private val ambiguous=Regex("\\b(?:execuc\\w*|mortes?|mort[oa]s?|matad[oa]s?|guerras?|bombarde\\w*|fatalidades?)\\b")
    private val sports=Regex("\\b(?:corinthians|timao|futebol|jogos?|partidas?|gols?|rodada|brasileirao|libertadores|sul-americana|copa do brasil|paulistao|classico|tecnico|elenco|campeonato|selecao|atacante|zagueiro|goleiro|volante|escalacao|placar|vitoria|derrota|empate|vaga|titulo|tabela)\\b")
    private fun normalize(t:String)=Normalizer.normalize(t,Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"").lowercase(Locale.ROOT)
    fun blocked(title:String,sportsSource:Boolean=false):Boolean {
        val text=normalize(title)
        if(strong.containsMatchIn(text))return true
        if(!ambiguous.containsMatchIn(text))return false
        return !(sportsSource || sports.containsMatchIn(text))
    }
}
