# SimpleTeleport

- プラグインを変更したら src/main/resources/wiki/更新履歴.md に追記する（PlugWiki の更新履歴ページになる）
- Wiki（PlugWiki）は、依頼のたびには読みに行かない（トークンの節約）。読むのは、依頼者が Wiki のもの（指示書・URL・ページ）を貼ったときと、「wikiを更新」と言ったときだけ。「wikiを更新」と言われたら、curl -s http://alphabbs.net:8080/ai-guide.md で最新の指示書を全文読み、その「wikiを更新 で行うこと」を行う（PlugWikiClient.java の版、増えた機能と .plugwiki-features、人の編集の取り込み）。それ以外は手元の src/main/resources/wiki/ の .md だけで作業する。コードを変えて手元の .md の説明と食い違ったら、毎回、直す文を提案するか依頼者に聞く
