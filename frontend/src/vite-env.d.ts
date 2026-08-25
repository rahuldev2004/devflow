/// <reference types="vite/client" />

/**
 * The environment variables this app reads.
 *
 * Declared rather than left to `vite/client`'s index signature so a typo in
 * `import.meta.env.VITE_API_BSAE_URL` is a type error instead of `undefined` at
 * runtime. Optional, because the app has a working default.
 *
 * One entry, and deliberately not two. There is no `VITE_APP_ENV` here: whether
 * this build is talking to a mocked or a live backend is not something the build
 * can know, and `GET /api/auth/providers` answers it authoritatively at runtime.
 * A second, build-time source for the same fact is a way to display the wrong
 * one.
 */
interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
