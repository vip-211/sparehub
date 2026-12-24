import { useEffect, useState } from 'react';

export default function ConnectionBanner() {
  const [online, setOnline] = useState(navigator.onLine);
  const [slow, setSlow] = useState(false);
  useEffect(() => {
    const net = () => setOnline(navigator.onLine);
    const wait = (e: Event) => setSlow((e as CustomEvent).detail);
    window.addEventListener('online', net);
    window.addEventListener('offline', net);
    window.addEventListener('api-slow', wait);
    return () => {
      window.removeEventListener('online', net);
      window.removeEventListener('offline', net);
      window.removeEventListener('api-slow', wait);
    };
  }, []);
  if (online && !slow) return null;
  return (
    <div role="status" className="fixed top-3 left-1/2 -translate-x-1/2 z-[100] rounded-full bg-slate-900 px-4 py-2 text-sm text-white shadow-lg whitespace-nowrap">
      {online ? 'Server is taking a while. Please wait…' : 'You are offline. Check your internet.'}
    </div>
  );
}
