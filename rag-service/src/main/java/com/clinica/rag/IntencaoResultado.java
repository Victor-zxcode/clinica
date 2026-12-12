package com.clinica.rag;

public record IntencaoResultado(
        boolean ePerguntaClinicaValida,
        boolean isPromptInjection,
        boolean isGibberishOuIncompreensivel,
        String motivoRejeicao) {
}