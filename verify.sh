#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p build/checks
javac -encoding UTF-8 -d build/checks verification/Checks.java verification/GlossaryCheck.java verification/QualityChecks.java verification/ContextChecks.java app/src/main/java/cn/zimu/local/{AcousticReview,CaptionAlignment,ContextWindow,Quality,TranslationReview,SpeechQueue,Drafts,SpeechText,LiveSegments,VoiceFloor,Captions,LocalSpeech,Glossary}.java
java -ea -cp build/checks cn.zimu.local.Checks
java -ea -cp build/checks cn.zimu.local.GlossaryCheck
java -ea -cp build/checks cn.zimu.local.QualityChecks
java -ea -cp build/checks cn.zimu.local.ContextChecks
javac -encoding UTF-8 -cp build/checks -d build/checks verification/DialogueChecks.java app/src/main/java/cn/zimu/local/DialogueWindow.java
java -ea -cp build/checks cn.zimu.local.DialogueChecks
