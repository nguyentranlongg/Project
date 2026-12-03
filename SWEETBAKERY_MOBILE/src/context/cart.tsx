import AsyncStorage from '@react-native-async-storage/async-storage';
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';

import type { Pastry } from '@/api';

const KEY = 'cart_v1';

export type CartItem = {
  pastryId: string;
  name: string;
  price: number;
  imageUrl?: string | null;
  qty: number;
};

type CartState = {
  items: CartItem[];
  count: number;
  total: number;
  add: (p: Pastry, qty?: number) => void;
  setQty: (pastryId: string, qty: number) => void;
  remove: (pastryId: string) => void;
  clear: () => void;
};

const CartContext = createContext<CartState | null>(null);

export function CartProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<CartItem[]>([]);
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    AsyncStorage.getItem(KEY)
      .then((raw) => {
        const parsed = raw ? JSON.parse(raw) : [];
        if (Array.isArray(parsed)) setItems(parsed);
      })
      .catch(() => {})
      .finally(() => setLoaded(true));
  }, []);

  useEffect(() => {
    if (loaded) AsyncStorage.setItem(KEY, JSON.stringify(items)).catch(() => {});
  }, [items, loaded]);

  const add = useCallback((p: Pastry, qty = 1) => {
    setItems((prev) => {
      const found = prev.find((i) => i.pastryId === p.id);
      if (found) return prev.map((i) => (i.pastryId === p.id ? { ...i, qty: Math.min(99, i.qty + qty) } : i));
      return [...prev, { pastryId: p.id, name: p.name, price: p.price ?? 0, imageUrl: p.imageUrl, qty }];
    });
  }, []);

  const setQty = useCallback((pastryId: string, qty: number) => {
    setItems((prev) =>
      qty <= 0 ? prev.filter((i) => i.pastryId !== pastryId) : prev.map((i) => (i.pastryId === pastryId ? { ...i, qty: Math.min(99, qty) } : i)),
    );
  }, []);

  const remove = useCallback((pastryId: string) => setItems((prev) => prev.filter((i) => i.pastryId !== pastryId)), []);
  const clear = useCallback(() => setItems([]), []);

  const value = useMemo(
    () => ({
      items,
      count: items.reduce((s, i) => s + i.qty, 0),
      total: items.reduce((s, i) => s + i.qty * i.price, 0),
      add,
      setQty,
      remove,
      clear,
    }),
    [items, add, setQty, remove, clear],
  );
  return <CartContext.Provider value={value}>{children}</CartContext.Provider>;
}

export function useCart() {
  const ctx = useContext(CartContext);
  if (!ctx) throw new Error('useCart must be used inside CartProvider');
  return ctx;
}
