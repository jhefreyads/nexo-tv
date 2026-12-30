# Instruções do repositório Nexo TV

## Sincronização obrigatória

Antes de alterar qualquer arquivo do projeto:

1. Confirme que está na branch `main`.
2. Verifique os remotes com `git remote -v`.
3. Sincronize com o repositório Nexo TV usando:

   ```bash
   git pull --rebase --autostash nexo-tv main
   ```

4. Se houver conflito, pare e peça orientação antes de continuar.

## Publicação obrigatória

Depois de concluir qualquer alteração:

1. Revise o diff e confirme que não há segredos, arquivos `.env`, credenciais ou artefatos gerados.
2. Execute os testes ou a build relevantes para a alteração.
3. Faça um commit objetivo na branch `main`.
4. Publique automaticamente com:

   ```bash
   git push nexo-tv main
   ```

5. Se o push falhar, informe o erro e não declare a alteração concluída.

Não use `origin` para este fluxo enquanto ele apontar para outro repositório; o remote oficial do Nexo TV é `nexo-tv`.
