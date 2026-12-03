package com.deskdock.app
import com.deskdock.app.util.*
import org.junit.Assert.*
import org.junit.Test
class NewsFilterTest{
 @Test fun policeAndSports(){
  assertTrue(NewsFilter.blocked("Polícia investiga execução em São Paulo"))
  assertTrue(NewsFilter.blocked("Homem é morto em tiroteio"))
  assertFalse(NewsFilter.blocked("Corinthians vence e sobe na tabela"))
  assertFalse(NewsFilter.blocked("São Paulo terá novas linhas de ônibus"))
 }
 @Test fun sportsContext(){
  assertFalse(NewsFilter.blocked("Guerra por vaga na Libertadores esquenta reta final"))
  assertFalse(NewsFilter.blocked("Corinthians vive jogo de vida ou morte contra o Santos"))
  assertFalse(NewsFilter.blocked("Morte súbita decide a série",true))
  assertTrue(NewsFilter.blocked("Guerra no Oriente Médio deixa mortos"))
  assertTrue(NewsFilter.blocked("Torcedor do Corinthians é agredido após clássico"))
  assertTrue(NewsFilter.blocked("Violência em estádio interrompe partida"))
 }
 @Test fun panels(){
  val enabled=setOf(DockModule.CLOCK,DockModule.NETWORK,DockModule.RSS)
  assertEquals(listOf(0,3),ProductivityLogic.pages(enabled,setOf(2)))
 }
}