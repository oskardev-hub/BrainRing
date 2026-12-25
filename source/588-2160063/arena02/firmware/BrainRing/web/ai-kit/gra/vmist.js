// Увесь зміст гри. Часто досить змінити лише цей файл і покласти файли в media/.
const SHOW = {
  title: 'Поле запитань',
  subtitle: 'Обирайте тему й тисніть першими',
  theme: 'auto',          // auto: сцена за порою року; або studiya, teatr, neon, svitla або своя з scena.css
  introVideo: '',         // відео заставки, наприклад 'media/start.mp4'
  introImage: '',
  music: '',              // тиха музика на полі, 'media/fon.mp3'
  pressSeconds: 20,       // скільки чекаємо натискання
  answerSeconds: 10,      // скільки думає команда
  chooser: 'lot',         // хто обирає питання: lot жереб перед кожним, winner хто відповів правильно
  // Що показати, коли команда натиснула. Ключ: номер команди.
  // 1: { photo: 'media/zhovti.jpg', video: 'media/zhovti.mp4', sound: 'media/zhovti.mp3', text: 'Ми знаємо!' }
  press: {}
};
// Обов'язкові: topic, price, text, answer. Додатково:
//   image, video, audio               разом із питанням
//   answerImage, answerVideo          разом із відповіддю
//   keep: true                        відео чи звук грає, доки хтось не натисне («Вгадай мелодію»)
//   options: ['А', 'Б', 'В', 'Г']     варіанти; answer має збігатися з одним із них
const QUESTIONS = [
  { topic: 'Природа', price: 100, text: 'Скільки ніг у павука?', answer: '8', options: ['6', '8', '10', '12'] },
  { topic: 'Природа', price: 200, text: 'Який газ рослини вбирають з повітря для фотосинтезу?', answer: 'Вуглекислий газ' },
  { topic: 'Природа', price: 300, text: 'Яка найбільша тварина на Землі?', answer: 'Синій кит' },
  { topic: 'Космос', price: 100, text: 'Яка планета найближча до Сонця?', answer: 'Меркурій' },
  { topic: 'Космос', price: 200, text: 'Яка планета на малюнку?', answer: 'Сатурн', image: 'media/planeta.svg' },
  { topic: 'Космос', price: 300, text: 'Хто першим полетів у космос?', answer: 'Юрій Гагарін' },
  { topic: 'Числа', price: 100, text: 'Скільки хвилин у двох годинах?', answer: '120' },
  { topic: 'Числа', price: 200, text: 'Скільки граней у куба?', answer: '6' },
  { topic: 'Числа', price: 300, text: 'Скільки буде 15 у квадраті?', answer: '225' }
];
