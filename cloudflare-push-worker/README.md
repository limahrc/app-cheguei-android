# Disparador Gratuito de Push FCM (Cloudflare Worker)

Este Worker permite enviar **Push Notifications FCM HTTP v1** (para acordar o celular do destinatário mesmo com o app fechado) mantendo o Firebase **100% no plano Spark gratuito** (sem Cloud Functions e sem cartão de crédito).

## Como publicar em 2 minutos

1. **Gere a chave privada da Service Account no Firebase Console:**
   - Acesse: https://console.firebase.google.com/project/app-cheguei-android/settings/serviceaccounts/adminsdk
   - Clique em **Gerar nova chave privada** para baixar o arquivo `.json` *(nunca faça commit desse arquivo no Git)*.

2. **Faça login e publique no Cloudflare Workers (plano gratuito: 100.000 requisições/dia):**
   ```powershell
   cd cloudflare-push-worker
   npx -y wrangler@latest login
   Get-Content "C:\caminho\para\sua-service-account.json" -Raw | npx -y wrangler@latest secret put FIREBASE_SERVICE_ACCOUNT_JSON
   npx -y wrangler@latest deploy
   ```

3. **Conecte a URL gerada no app Android:**
   - Copie a URL exibida no final do deploy (ex: `https://cheguei-push-worker.seu-subdominio.workers.dev`) e adicione ao arquivo `local.properties` na raiz do projeto Android:
     ```properties
     PUSH_WORKER_URL=https://cheguei-push-worker.seu-subdominio.workers.dev
     ```
   - Recompile o app. A partir daí, além do listener em tempo real do Firestore, todo evento `ARRIVED` também acionará automaticamente o Push FCM oficial!
