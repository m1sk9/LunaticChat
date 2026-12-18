import type { DefaultTheme } from 'vitepress';

export const ja: DefaultTheme.Config = {
  editLink: {
    pattern: 'https://github.com/m1sk9/LunaticChat/edit/main/website/src/:path',
    text: 'GitHub で編集',
  },
  nav: [
    { link: '/ja/download', text: 'ダウンロード' },
    { link: '/ja/docs/getting-started', text: 'ドキュメント' },
    { link: '/ja/changelog/overview', text: '更新履歴' },
  ],
  sidebar: {
    '/ja/docs/': [
      {
        link: '/ja/docs/getting-started',
        text: 'はじめる',
      },
      {
        link: '/ja/docs/configuration',
        text: '設定',
      },
      {
        link: '/ja/docs/permissions',
        text: 'パーミッション',
      },
      {
        text: '機能ガイド',
        items: [
          {
            link: '/ja/docs/features/direct-message',
            text: 'ダイレクトメッセージ',
          },
          {
            link: '/ja/docs/features/channel-chat',
            text: 'チャンネルチャット',
          },
          {
            link: '/ja/docs/features/japanese-conversion',
            text: 'ローマ字変換',
          },
          {
            link: '/ja/docs/features/velocity',
            text: 'Velocity 連携',
          },
          {
            link: '/ja/docs/features/message-logging',
            text: 'メッセージログ',
          },
          {
            link: '/ja/docs/features/admin',
            text: '管理者向け機能',
          },
        ],
      },
      {
        text: 'リファレンス',
        items: [
          {
            link: '/ja/docs/reference/commands',
            text: 'コマンド一覧',
          },
          {
            link: '/ja/docs/reference/message-format',
            text: 'メッセージフォーマット',
          },
          {
            link: '/ja/docs/reference/player-settings',
            text: 'プレイヤー設定',
          },
          {
            link: '/ja/docs/reference/compatibility',
            text: 'Paper / Velocity 互換性',
          },
        ],
      },
      {
        text: '開発者向けガイド',
        items: [
          {
            link: '/ja/docs/developers/introduction',
            text: 'はじめに',
          },
          {
            text: '設計/アーキテクチャ',
            link: '/ja/docs/developers/architecture',
            items: [
              {
                link: '/ja/docs/developers/engine',
                text: 'engine - 共通カーネル',
              },
              {
                link: '/ja/docs/developers/platform-paper',
                text: 'platform-paper - Paper / Folia プラグイン本体',
              },
              {
                link: '/ja/docs/developers/platform-velocity',
                text: 'platform-velocity - Velocity プラグイン本体 (プロキシ中継)',
              },
            ],
          },
          {
            link: '/ja/docs/developers/resource',
            text: 'ビルド・リリース・バージョニング',
          },
        ],
      },
    ],
    '/ja/changelog/': [
      /**
      {
        link: '/ja/changelog/overview',
        text: 'パッチノート',
      },
      */
      {
        text: 'Paper',
        items: [
          {
            text: 'v1',
            items: [
              {
                link: '/ja/changelog/paper/v1.7.4',
                text: 'v1.7.4',
              },
              {
                link: '/ja/changelog/paper/v1.7.3',
                text: 'v1.7.3',
              },
              {
                link: '/ja/changelog/paper/v1.7.2',
                text: 'v1.7.2',
              },
              {
                link: '/ja/changelog/paper/v1.7.1',
                text: 'v1.7.1',
              },
              {
                link: '/ja/changelog/paper/v1.7.0',
                text: 'v1.7.0',
              },
              {
                link: '/ja/changelog/paper/v1.6.0',
                text: 'v1.6.0',
              },
              {
                link: '/ja/changelog/paper/v1.5.0',
                text: 'v1.5.0',
              },
              {
                link: '/ja/changelog/paper/v1.4.0',
                text: 'v1.4.0',
              },
              {
                link: '/ja/changelog/paper/v1.3.0',
                text: 'v1.3.0',
              },
            ],
          },
        ],
      },
      {
        text: 'Velocity',
        items: [
          {
            text: 'v1',
            items: [
              {
                link: '/ja/changelog/velocity/v1.4.3',
                text: 'v1.4.3',
              },
              {
                link: '/ja/changelog/velocity/v1.4.2',
                text: 'v1.4.2',
              },
              {
                link: '/ja/changelog/velocity/v1.4.1',
                text: 'v1.4.1',
              },
              {
                link: '/ja/changelog/velocity/v1.4.0',
                text: 'v1.4.0',
              },
              {
                link: '/ja/changelog/velocity/v1.3.1',
                text: 'v1.3.1',
              },
              {
                link: '/ja/changelog/velocity/v1.3.0',
                text: 'v1.3.0',
              },
              {
                link: '/ja/changelog/velocity/v1.2.0',
                text: 'v1.2.0',
              },
            ],
          },
        ],
      },
    ],
  },
};
