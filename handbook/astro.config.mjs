// @ts-check
// Site layout follows the OpenPocketCine handbook (Astro Starlight, Apache-2.0).
import { defineConfig } from 'astro/config';
import starlight from '@astrojs/starlight';

// The deploy workflow passes the GitHub Pages address; local preview is the site root.
const repository = process.env.GITHUB_REPOSITORY || '';
const [owner, name] = repository.split('/');

export default defineConfig({
  site: owner ? `https://${owner}.github.io` : undefined,
  base: process.env.HANDBOOK_BASE || '/',
  trailingSlash: 'always',
  integrations: [
    starlight({
      title: 'OpenSparkCine',
      description: 'Open field monitor for the Pixboom Spark cinema camera.',
      logo: { src: './src/assets/icon.png', alt: 'OpenSparkCine' },
      favicon: 'favicon.png',
      social: repository
        ? [{ icon: 'github', label: 'GitHub', href: `https://github.com/${repository}` }]
        : [],
      sidebar: [
        {
          label: 'Getting started',
          items: [
            { label: 'Overview', slug: '' },
            { label: 'Setup and build', slug: 'guides/setup' },
            { label: 'Troubleshooting', slug: 'guides/troubleshooting' },
          ],
        },
        {
          label: 'Using the app',
          items: [
            { label: 'Features', slug: 'guides/features' },
            { label: 'Camera limits', slug: 'guides/limits' },
          ],
        },
        { label: 'About', items: [{ label: 'Credits and licence', slug: 'credits' }] },
      ],
    }),
  ],
});
