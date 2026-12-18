import { Component, type ErrorInfo, type ReactNode } from 'react';

interface State { failed: boolean }

/** Last line of defence: a render bug shows a friendly message instead of a blank page. */
export default class ErrorBoundary extends Component<{ children: ReactNode }, State> {
  state: State = { failed: false };

  static getDerivedStateFromError(): State {
    return { failed: true };
  }

  componentDidCatch(error: Error, info: ErrorInfo): void {
    console.error('UI error', error.message, info.componentStack);
  }

  render() {
    if (!this.state.failed) return this.props.children;
    return (
      <div className="container narrow">
        <div className="card notice">
          <h2>Something went wrong</h2>
          <p>Please reload the page. Your booking, if any, is safe on the server.</p>
          <button className="btn btn-primary" onClick={() => window.location.assign('/')}>Back to home</button>
        </div>
      </div>
    );
  }
}
