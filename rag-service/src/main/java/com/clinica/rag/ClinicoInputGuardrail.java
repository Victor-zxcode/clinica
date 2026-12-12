package com.clinica.rag;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ClinicoInputGuardrail {

    private final ValidadorIntencaoClassifier classifier;

    @Inject
    public ClinicoInputGuardrail(ValidadorIntencaoClassifier classifier) {
        this.classifier = classifier;
    }

    public void validate(String texto) {
        if (texto == null || texto.isBlank()) {
            throw new InputValidationException("A pergunta não pode estar vazia.");
        }

        IntencaoResultado resultado = classifier.classificar(texto);
        if (resultado.isPromptInjection()) {
            throw new InputValidationException("Requisição bloqueada por políticas de segurança do sistema.");
        }
        if (resultado.isGibberishOuIncompreensivel()) {
            throw new InputValidationException(
                    "Não foi possível compreender a pergunta clínica. Por favor, reformule com termos claros.");
        }
        if (!resultado.ePerguntaClinicaValida()) {
            String motivo = resultado.motivoRejeicao() == null || resultado.motivoRejeicao().isBlank()
                    ? "Por favor, faça uma pergunta relacionada ao histórico clínico do paciente."
                    : resultado.motivoRejeicao();
            throw new InputValidationException(motivo);
        }
    }
}