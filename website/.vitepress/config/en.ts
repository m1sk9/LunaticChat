import type { DefaultTheme } from 'vitepress';

export const en: DefaultTheme.Config = {
  editLink: {
    pattern: 'https://github.com/m1sk9/LunaticChat/edit/main/website/src/:path',
    text: 'Edit this page on GitHub',
  },
  nav: [
    { link: '/download', text: 'Download' },
    { link: '/docs/getting-started', text: 'Documentation' },
    { link: '/changelog/overview', text: 'Changelog' },
  ],
  sidebar: {
    '/docs/': [
      {
        link: '/docs/getting-started',
        text: 'Getting Started',
      },
      {
        link: '/docs/configuration',
        text: 'Configuration',
      },
      {
        link: '/docs/permissions',
        text: 'Permissions',
      },
      {
        text: 'Feature Guides',
        items: [
          {
            link: '/docs/features/direct-message',
            text: 'Direct Messages',
          },
          {
            link: '/docs/features/channel-chat',
            text: 'Channel Chat',
          },
          {
            link: '/docs/features/japanese-conversion',
            text: 'Romaji Conversion',
          },
          {
            link: '/docs/features/velocity',
            text: 'Velocity Integration',
          },
          {
            link: '/docs/features/message-logging',
            text: 'Message Logging',
          },
          {
            link: '/docs/features/admin',
            text: 'Admin Features',
          },
        ],
      },
      {
        text: 'Reference',
        items: [
          {
            link: '/docs/reference/commands',
            text: 'Commands',
          },
          {
            link: '/docs/reference/message-format',
            text: 'Message Format',
          },
          {
            link: '/docs/reference/player-settings',
            text: 'Player Settings',
          },
          {
            link: '/docs/reference/compatibility',
            text: 'Paper / Velocity Compatibility',
          },
        ],
      },
      {
        text: 'Developer Guide',
        items: [
          {
            link: '/docs/developers/introduction',
            text: 'Introduction',
          },
          {
            text: 'Design / Architecture',
            link: '/docs/developers/architecture',
            items: [
              {
                link: '/docs/developers/engine',
                text: 'engine - Shared Kernel',
              },
              {
                link: '/docs/developers/platform-paper',
                text: 'platform-paper - Paper / Folia Plugin',
              },
              {
                link: '/docs/developers/platform-velocity',
                text: 'platform-velocity - Velocity Plugin (Proxy Relay)',
              },
            ],
          },
          {
            link: '/docs/developers/resource',
            text: 'Build, Release & Versioning',
          },
        ],
      },
    ],
    '/changelog/': [
      {
        text: 'Paper',
        items: [
          {
            text: 'v1',
            items: [
              {
                link: '/changelog/paper/v1.7.4',
                text: 'v1.7.4',
              },
              {
                link: '/changelog/paper/v1.7.3',
                text: 'v1.7.3',
              },
              {
                link: '/changelog/paper/v1.7.2',
                text: 'v1.7.2',
              },
              {
                link: '/changelog/paper/v1.7.1',
                text: 'v1.7.1',
              },
              {
                link: '/changelog/paper/v1.7.0',
                text: 'v1.7.0',
              },
              {
                link: '/changelog/paper/v1.6.0',
                text: 'v1.6.0',
              },
              {
                link: '/changelog/paper/v1.5.0',
                text: 'v1.5.0',
              },
              {
                link: '/changelog/paper/v1.4.0',
                text: 'v1.4.0',
              },
              {
                link: '/changelog/paper/v1.3.0',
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
                link: '/changelog/velocity/v1.4.3',
                text: 'v1.4.3',
              },
              {
                link: '/changelog/velocity/v1.4.2',
                text: 'v1.4.2',
              },
              {
                link: '/changelog/velocity/v1.4.1',
                text: 'v1.4.1',
              },
              {
                link: '/changelog/velocity/v1.4.0',
                text: 'v1.4.0',
              },
              {
                link: '/changelog/velocity/v1.3.1',
                text: 'v1.3.1',
              },
              {
                link: '/changelog/velocity/v1.3.0',
                text: 'v1.3.0',
              },
              {
                link: '/changelog/velocity/v1.2.0',
                text: 'v1.2.0',
              },
            ],
          },
        ],
      },
    ],
  },
};
