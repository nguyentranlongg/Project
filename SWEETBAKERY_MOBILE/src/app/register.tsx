import { router } from 'expo-router';
import { useState } from 'react';
import { Alert, KeyboardAvoidingView, Platform, ScrollView, Text, View } from 'react-native';

import { authApi } from '@/api';
import { Button, Field, styles } from '@/components/ui';
import { spacing } from '@/constants/theme';
import { useAuth } from '@/context/auth';

type Form = {
  lastName: string;
  firstName: string;
  username: string;
  email: string;
  phoneNumber: string;
  address: string;
  password: string;
  confirmPassword: string;
};

const EMPTY: Form = { lastName: '', firstName: '', username: '', email: '', phoneNumber: '', address: '', password: '', confirmPassword: '' };

function validate(f: Form): Partial<Record<keyof Form, string>> {
  const e: Partial<Record<keyof Form, string>> = {};
  if (!f.lastName.trim()) e.lastName = 'Nhập họ';
  if (!f.firstName.trim()) e.firstName = 'Nhập tên';
  if (!/^[A-Za-z0-9_.]{3,}$/.test(f.username.trim())) e.username = 'Ít nhất 3 ký tự, chỉ gồm chữ không dấu, số, _ .';
  if (!/^\S+@\S+\.\S+$/.test(f.email.trim())) e.email = 'Email không hợp lệ';
  if (!/^0\d{9}$/.test(f.phoneNumber.trim())) e.phoneNumber = 'Số điện thoại gồm 10 số, bắt đầu bằng 0';
  if (!f.address.trim()) e.address = 'Nhập địa chỉ giao hàng';
  if (f.password.length < 5) e.password = 'Mật khẩu ít nhất 5 ký tự';
  if (f.confirmPassword !== f.password) e.confirmPassword = 'Mật khẩu nhập lại không khớp';
  return e;
}

export default function RegisterScreen() {
  const { login } = useAuth();
  const [form, setForm] = useState<Form>(EMPTY);
  const [errors, setErrors] = useState<Partial<Record<keyof Form, string>>>({});
  const [loading, setLoading] = useState(false);
  const set = (k: keyof Form) => (v: string) => setForm((f) => ({ ...f, [k]: v }));

  const submit = async () => {
    const e = validate(form);
    setErrors(e);
    if (Object.keys(e).length) return;
    setLoading(true);
    try {
      const body = Object.fromEntries(Object.entries(form).map(([k, v]) => [k, k.includes('assword') ? v : v.trim()])) as Form;
      await authApi.register(body);
      await login(body.username, body.password);
      Alert.alert('Đăng ký thành công', 'Chào mừng bạn đến với Sweet Bakery!');
      router.dismissTo('/');
    } catch (err) {
      Alert.alert('Đăng ký thất bại', (err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <KeyboardAvoidingView style={styles.screen} behavior={Platform.OS === 'ios' ? 'padding' : undefined} keyboardVerticalOffset={90}>
      <ScrollView contentInsetAdjustmentBehavior="automatic" contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Text style={styles.muted}>Điền thông tin để tạo tài khoản mua hàng.</Text>
        <View style={{ flexDirection: 'row', gap: spacing.md }}>
          <View style={{ flex: 1 }}>
            <Field label="Họ" value={form.lastName} onChangeText={set('lastName')} error={errors.lastName} />
          </View>
          <View style={{ flex: 1 }}>
            <Field label="Tên" value={form.firstName} onChangeText={set('firstName')} error={errors.firstName} />
          </View>
        </View>
        <Field label="Tên đăng nhập" value={form.username} onChangeText={set('username')} autoCapitalize="none" autoCorrect={false} error={errors.username} />
        <Field label="Email" value={form.email} onChangeText={set('email')} autoCapitalize="none" keyboardType="email-address" error={errors.email} />
        <Field label="Số điện thoại" value={form.phoneNumber} onChangeText={set('phoneNumber')} keyboardType="phone-pad" error={errors.phoneNumber} />
        <Field label="Địa chỉ giao hàng" value={form.address} onChangeText={set('address')} multiline error={errors.address} />
        <Field label="Mật khẩu" value={form.password} onChangeText={set('password')} secureTextEntry error={errors.password} />
        <Field label="Nhập lại mật khẩu" value={form.confirmPassword} onChangeText={set('confirmPassword')} secureTextEntry error={errors.confirmPassword} />
        <Button title="Tạo tài khoản" onPress={submit} loading={loading} />
      </ScrollView>
    </KeyboardAvoidingView>
  );
}
