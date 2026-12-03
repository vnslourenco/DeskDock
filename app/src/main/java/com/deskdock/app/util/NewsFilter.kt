package com.deskdock.app.util
import java.text.Normalizer
import java.util.Locale
object NewsFilter {
    private val bad=Regex("\\b(?:polici(?:a|al|ais)|crime(?:s)?|criminos[oa]s?|homicidios?|feminicidios?|assassin\\w*|execuc\\w*|executad[oa]s?|tiroteios?|chacinas?|massacres?|estupros?|estuprad\\w*|sequestros?|sequestrad\\w*|trafic\\w*|latrocinios?|roubos?|assalt\\w*|furtos?|pres[oa]s?|prisao|presidio|cadeia|faccoes?|bandidos?|mortes?|mort[oa]s?|matou|mataram|matad[oa]s?|esfaque\\w*|suicidios?|agress\\w*|violenc\\w*|abusos? sexuais|guerras?|bombarde\\w*|atentados?|terroris\\w*|corpos? encontrad\\w*|fatalidades?|acidente fatal)\\b")
    fun blocked(title:String):Boolean {
        val text=Normalizer.normalize(title,Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"").lowercase(Locale.ROOT)
        return bad.containsMatchIn(text)
    }
}
