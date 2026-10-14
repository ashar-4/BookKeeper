import { Router as ExpressRouter } from 'express';

export class HttpError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}
export const asyncHandler = (handler) => (req, res, next) =>
  Promise.resolve().then(() => handler(req, res, next)).catch(next);

// Wrap every route handler, including middleware, on Express 4.
export function Router(options) {
  const router = ExpressRouter(options);
  for (const method of ['get', 'post', 'put', 'patch', 'delete']) {
    const register = router[method].bind(router);
    router[method] = (path, ...handlers) => register(path, ...handlers.flat().map(asyncHandler));
  }
  return router;
}
export function errorHandler(err, req, res, next) {
  if (res.headersSent) return next(err);
  let status = err.status || 500;
  let message = status < 500 ? err.message : 'Request failed';
  if (['22P02', '22007', '22008', '23514'].includes(err.code)) {
    status = 400; message = 'Invalid input';
  } else if (err.code === '23503') {
    status = 400; message = 'Referenced record is unavailable in this family';
  } else if (err.code === '23505') {
    status = 409; message = 'Record already exists';
  } else if (['57014', '53300', '08006'].includes(err.code)) {
    status = 503; message = 'Service temporarily unavailable';
  }
  if (status >= 500) console.error('Request failed', { path: req.path, code: err.code, message: err.message });
  res.status(status).json({ error: message });
}
