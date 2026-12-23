from flask import Flask, request, jsonify
from nickname_generator import generate_nickname
import random
import os

app = Flask(__name__)

MAX_NUM_CHARS = 20
MAX_SEED_CHARS = 10
ALLOWED_METHODS = ('deep_learning', 'markov_chain')


def _allowed_origins():
    """ALLOWED_ORIGINS 환경변수(쉼표 구분)에 적힌 출처만 브라우저 호출을 받는다.

    🛑 프론트(MyPage)는 브라우저에서 이 서비스를 직접 부른다. 출처가 달라서 CORS
       응답 헤더가 없으면 브라우저가 응답을 버린다. 전에는 헤더를 하나도 안 줘서
       닉네임 생성 단추가 운영에서 동작할 수 없었다. "*" 는 받지 않는다.
    """
    raw = os.getenv('ALLOWED_ORIGINS', '')
    return {o.strip().rstrip('/') for o in raw.split(',') if o.strip() and o.strip() != '*'}


@app.after_request
def add_headers(response):
    origin = request.headers.get('Origin')
    if origin and origin.rstrip('/') in _allowed_origins():
        response.headers['Access-Control-Allow-Origin'] = origin
        response.headers['Vary'] = 'Origin'
    response.headers['X-Content-Type-Options'] = 'nosniff'
    return response


@app.route('/generate_nickname', methods=['GET'])
def generate_nickname_api():
    # 닉네임 생성 방식 (deep_learning 또는 markov_chain)
    method = request.args.get('method', 'deep_learning')
    seed_text = request.args.get('seed_text', None)   # 시작 문자열

    # 🛑 전에는 int() 를 try 밖에서 불러 숫자가 아니면 500 이 났고, 길이에 상한이
    #    없어 num_chars=100000000 같은 요청이 그대로 생성기로 갔다.
    try:
        num_chars = int(request.args.get('num_chars', 10))  # 생성할 닉네임 길이
    except ValueError:
        return jsonify({'error': 'num_chars must be an integer'}), 400
    if not 1 <= num_chars <= MAX_NUM_CHARS:
        return jsonify({'error': f'num_chars must be between 1 and {MAX_NUM_CHARS}'}), 400
    if method not in ALLOWED_METHODS:
        return jsonify({'error': "Invalid method. Choose 'deep_learning' or 'markov_chain'"}), 400
    if seed_text is not None and len(seed_text) > MAX_SEED_CHARS:
        return jsonify({'error': f'seed_text must be at most {MAX_SEED_CHARS} characters'}), 400

    # 시작 문자열이 제공되지 않으면 랜덤으로 선택
    if seed_text is None:
        seed_text = random.choice(['별', '달', '구름', '바람', '해'])

    try:
        nickname = generate_nickname(method, seed_text, num_chars)
        return jsonify({'nickname': nickname})
    except ValueError as e:
        # 잘못된 method 값 등 부르는 쪽이 고칠 수 있는 것
        return jsonify({'error': str(e)}), 400
    except RuntimeError:
        # 🛑 TensorFlow 나 모델 로드가 안 되는 것은 **부르는 쪽 잘못이 아니다.**
        #    500 으로 뭉개면 「서버 오류」만 보여서 무엇이 빠졌는지 알 수 없다.
        #    503 과 함께 쓸 수 있는 방식을 같이 알려 준다.
        #    예외 문장은 응답에 싣지 않는다(모듈 이름, 파일 경로가 들어 있다). 서버 로그에 남긴다.
        app.logger.exception('deep_learning nickname generation failed')
        return jsonify({
            'error': 'deep_learning method is unavailable',
            'available_methods': ['markov_chain'],
        }), 503


@app.route('/health', methods=['GET'])
def health():
    """살아 있나. 🛑 어느 방식이 쓸 수 있는지도 같이 알려 준다.

    전에는 끝점이 하나뿐이라 서비스가 반쯤 고장난 것(마르코프는 되고 딥러닝은
    안 되는 상태)을 밖에서 알 길이 없었다. Render 의 헬스 체크도 걸 자리가
    없었다.
    """
    methods = ['markov_chain']
    dl_error = None
    try:
        from nickname_generator import _load_dl
        _load_dl()
        methods.append('deep_learning')
    except Exception as exc:
        # 예외 종류만 싣는다. 메시지에는 파일 경로 같은 내부 정보가 들어 있다
        app.logger.warning('deep_learning unavailable: %s', exc)
        dl_error = type(exc).__name__
    body = {'status': 'ok', 'available_methods': methods}
    if dl_error:
        body['deep_learning_error'] = dl_error
    return jsonify(body)


if __name__ == '__main__':
    debug = os.getenv("FLASK_DEBUG", "false").lower() == "true"
    app.run(debug=debug)
