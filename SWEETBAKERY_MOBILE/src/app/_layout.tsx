import { DefaultTheme, Stack, ThemeProvider } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { useEffect } from 'react';

import { colors } from '@/constants/theme';
import { AuthProvider, useAuth } from '@/context/auth';
import { CartProvider } from '@/context/cart';

SplashScreen.preventAutoHideAsync();

const theme = {
  ...DefaultTheme,
  colors: { ...DefaultTheme.colors, primary: colors.primary, background: colors.bg, card: colors.card, text: colors.text },
};

function RootStack() {
  const { ready } = useAuth();
  useEffect(() => {
    if (ready) SplashScreen.hideAsync();
  }, [ready]);
  if (!ready) return null;

  return (
    <Stack
      screenOptions={{
        headerTintColor: colors.primaryDark,
        headerTitleStyle: { fontWeight: '700', color: colors.text },
        headerBackButtonDisplayMode: 'minimal',
        contentStyle: { backgroundColor: colors.bg },
      }}>
      <Stack.Screen name="(shop)" options={{ headerShown: false }} />
      <Stack.Screen name="product/[id]" options={{ title: 'Chi tiết bánh' }} />
      <Stack.Screen name="checkout" options={{ title: 'Đặt hàng' }} />
      <Stack.Screen name="payment/[id]" options={{ title: 'Thanh toán chuyển khoản' }} />
      <Stack.Screen name="payment-result" options={{ title: 'Kết quả thanh toán', headerBackVisible: false, gestureEnabled: false }} />
      <Stack.Screen name="order/[id]" options={{ title: 'Chi tiết đơn hàng' }} />
      <Stack.Screen name="login" options={{ title: 'Đăng nhập', presentation: 'modal' }} />
      <Stack.Screen name="register" options={{ title: 'Tạo tài khoản' }} />
    </Stack>
  );
}

export default function RootLayout() {
  return (
    <ThemeProvider value={theme}>
      <AuthProvider>
        <CartProvider>
          <StatusBar style="dark" />
          <RootStack />
        </CartProvider>
      </AuthProvider>
    </ThemeProvider>
  );
}
