CREATE TABLE tb_pagamentos (
    id BIGSERIAL PRIMARY KEY,
    consulta_id BIGINT NOT NULL REFERENCES tb_consultas(id),
    forma_pagamento VARCHAR(30) NOT NULL
        CHECK (forma_pagamento IN ('PIX', 'CARTAO_CREDITO', 'CARTAO_DEBITO', 'DINHEIRO', 'CONVENIO')),
    valor NUMERIC(10, 2) NOT NULL CHECK (valor > 0),
    registrado_por BIGINT NOT NULL REFERENCES tb_usuarios(id),
    recebido_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    observacoes TEXT
);

CREATE INDEX idx_pagamento_recebido_em ON tb_pagamentos (recebido_em);
CREATE INDEX idx_pagamento_consulta ON tb_pagamentos (consulta_id);
