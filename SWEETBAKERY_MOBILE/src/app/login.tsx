import { router } from 'expo-router';
import { useState } from 'react';
import { Alert, KeyboardAvoidingView, Platform, ScrollView, Text } from 'react-native';

import { Button, Field, styles } from '@/components/ui';
import { colors } from '@/constants/theme';
import { useAuth } from '@/context/auth';

export default function LoginScreen() {
  const { login } = useAuth();
  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);

  const submit = async () => {
    if (!identifier.trim() || !password) {
      Alert.alert('Thiếu thông tin', 'Nhập tên đăng nhập/email và mật khẩu.');
      return;
    }
    setLoading(true);
    try {
      await login(identifier, password);
      if (router.canGoBack()) router.back();
      else router.replace('/');
    } catch (e) {
      Alert.alert('Đăng nhập thất bại', (e as Error).message || 'Sai tên đăng nhập hoặc mật khẩu.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <KeyboardAvoidingView style={styles.screen} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <ScrollView contentInsetAdjustmentBehavior="automatic" contentContainerStyle={[styles.content, { paddingTop: 32 }]} keyboardShouldPersistTaps="handled">
        <Text style={[styles.title, { color: colors.primaryDark, fontSize: 26 }]}>Sweet Bakery 🧁</Text>
        <Text style={styles.muted}>Đăng nhập để đặt bánh và theo dõi đơn hàng.</Text>
        <Field label="Tên đăng nhập hoặc email" value={identifier} onChangeText={setIdentifier} autoCapitalize="none" autoCorrect={false} textContentType="username" />
        <Field label="Mật khẩu" value={password} onChangeText={setPassword} secureTextEntry textContentType="password" onSubmitEditing={submit} returnKeyType="go" />
        <Button title="Đăng nhập" onPress={submit} loading={loading} />
        <Button title="Chưa có tài khoản? Đăng ký" variant="ghost" onPress={() => router.push('/register')} />
      </ScrollView>
    </KeyboardAvoidingView>
  );
}
